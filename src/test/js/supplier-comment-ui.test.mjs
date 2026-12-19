// Run against an isolated application database and Chrome DevTools; no npm packages required.
import assert from "node:assert/strict";
import test from "node:test";

async function exerciseSupplierComments() {
  const wait = async check => {
    for (let i = 0; i < 500; i++) {
      if (check()) return;
      await new Promise(resolve => setTimeout(resolve, 10));
    }
    throw new Error("Timeout waiting for UI state");
  };
  const check = (condition, message) => { if (!condition) throw new Error(message); };
  const byId = id => document.getElementById(id);
  const card = id => [...byId("purchasing-list").querySelectorAll(".order-card")]
    .find(el => el.querySelector("h3").textContent.startsWith("Закупка " + id + " ·"));
  const open = id => document.querySelector(`[data-action="supplier-response"][data-id="${id}"]`).click();
  await wait(() => window.FFN && FFN.appState.connection === "ok");
  const supplierId = FFN.appState.data.suppliers[0].id;
  const productId = FFN.appState.data.products[0].id;
  const ids = [];
  for (let i = 0; i < 4; i++) {
    const created = await FFN.api("/api/supplies", {
      method: "POST", body: { supplierId, lines: [{ productId, quantity: 1 }] }
    });
    await FFN.api("/api/supplies/" + created.id + "/send", { method: "POST" });
    ids.push(created.id);
  }
  await FFN.reload();
  open(ids[0]);
  byId("supplier-comment").value = "черновик другого заказа";
  byId("supplier-decision").value = "REJECTED";
  byId("dialog-supplier-response").close();
  open(ids[0]);
  check(byId("supplier-comment").value === "черновик другого заказа" && byId("supplier-decision").value === "REJECTED",
    "reopening the same order discarded its draft response");
  byId("dialog-supplier-response").close();
  open(ids[1]);
  check(byId("supplier-comment").value === "" && byId("supplier-decision").value === "CONFIRMED",
    "dialog retained another order's comment or decision");
  byId("dialog-supplier-response").close();

  const comment = '<img src=x onerror=alert(1)> подтверждаем отгрузку';
  open(ids[0]);
  byId("supplier-comment").value = comment;
  byId("form-supplier-response").requestSubmit();
  await wait(() => !byId("dialog-supplier-response").open);
  check(card(ids[0]).textContent.includes("Комментарий поставщика: " + comment), "confirmed comment is not visible");
  check(!card(ids[0]).querySelector("img"), "comment was interpreted as HTML");
  check((await FFN.api("/api/supplies/" + ids[0])).responseComment === comment, "detail API lost comment");
  card(ids[0]).querySelector('[data-action="dispatch"]').click();
  await wait(() => card(ids[0]) && card(ids[0]).querySelector('[data-action="arrive"]'));
  check(card(ids[0]).textContent.includes(comment), "comment disappeared after dispatch");

  const longComment = "Ж".repeat(500);
  open(ids[1]);
  byId("supplier-decision").value = "REJECTED";
  byId("supplier-comment").value = longComment;
  byId("form-supplier-response").requestSubmit();
  await wait(() => !byId("dialog-supplier-response").open);
  check(card(ids[1]).textContent.includes(longComment), "rejected comment is not visible");
  check(card(ids[1]).scrollWidth <= card(ids[1]).clientWidth + 1, "long comment overflows card");
  check((await FFN.api("/api/supplies/" + ids[1])).delivery.status === "CANCELLED", "rejection did not cancel delivery");

  open(ids[2]);
  check(byId("supplier-comment").value === "" && byId("supplier-decision").value === "CONFIRMED",
    "new response inherited previous values");
  byId("form-supplier-response").requestSubmit();
  await wait(() => !byId("dialog-supplier-response").open);
  check(!card(ids[2]).textContent.includes("Комментарий поставщика:"), "empty comment was displayed");
  check((await FFN.api("/api/supplies/" + ids[2])).responseComment === "", "empty comment was not preserved");
  const list = await FFN.api("/api/supplies");
  check(list.find(item => item.id === ids[0]).responseComment === comment, "list API lost comment");
  location.hash = "#inventory";
  await wait(() => FFN.appState.route === "inventory" && FFN.appState.connection === "ok");
  location.hash = "#purchasing";
  await wait(() => FFN.appState.route === "purchasing" && FFN.appState.connection === "ok");
  check(card(ids[0]).textContent.includes(comment), "comment disappeared after navigation");

  await FFN.api("/api/supplies/" + ids[3] + "/respond", {
    method: "POST", body: { decision: "CONFIRMED", comment: "исходный ответ" }
  });
  open(ids[3]);
  byId("supplier-decision").value = "REJECTED";
  byId("supplier-comment").value = "новый ответ";
  byId("form-supplier-response").requestSubmit();
  await wait(() => byId("dialog-response-status").textContent.includes("уже зафиксировано"));
  check(byId("dialog-supplier-response").open && byId("supplier-comment").value === "новый ответ",
    "error discarded the user's input");
  check((await FFN.api("/api/supplies/" + ids[3])).responseComment === "исходный ответ",
    "conflicting response replaced the original comment");
  byId("dialog-supplier-response").close();
  return { ids, comment, longComment, viewport: innerWidth, cardWidth: card(ids[1]).clientWidth };
}

async function verifyAfterReload(result) {
  for (let i = 0; i < 500 && (!window.FFN || FFN.appState.connection !== "ok"); i++) {
    await new Promise(resolve => setTimeout(resolve, 10));
  }
  const cards = [...document.querySelectorAll("#purchasing-list .order-card")];
  const card = id => cards.find(el => el.querySelector("h3").textContent.startsWith("Закупка " + id + " ·"));
  if (!card(result.ids[0]).textContent.includes(result.comment) ||
      !card(result.ids[1]).textContent.includes(result.longComment)) {
    throw new Error("comments disappeared after page reload");
  }
  return true;
}

test("supplier response comments survive API round trip and page reload", async () => {
  const browserUrl = process.env.CHROME_CDP_URL || "http://127.0.0.1:9223";
  const appUrl = process.env.SUPPLIER_UI_URL || "http://127.0.0.1:45612/#purchasing";
  const version = await (await fetch(browserUrl + "/json/version")).json();
  const socket = new WebSocket(version.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => {
    socket.addEventListener("open", resolve, { once: true });
    socket.addEventListener("error", reject, { once: true });
  });
  let id = 0, pageLoaded;
  const pending = new Map(), exceptions = [], consoleProblems = [], networkProblems = [], statuses = [];
  socket.addEventListener("message", event => {
    const message = JSON.parse(event.data);
    if (message.method === "Runtime.exceptionThrown") exceptions.push(message.params.exceptionDetails.text);
    if (message.method === "Runtime.consoleAPICalled" && ["error", "warning"].includes(message.params.type)) {
      consoleProblems.push(message.params.args.map(arg => arg.value || arg.description).join(" "));
    }
    if (message.method === "Network.loadingFailed" && !message.params.canceled) networkProblems.push(message.params.errorText);
    if (message.method === "Network.responseReceived") {
      const { status, url } = message.params.response;
      if (url.includes("/api/")) statuses.push({ status, path: new URL(url).pathname });
      if (status >= 400 && !(status === 503 && url.includes("/api/analytics/completed-orders")) &&
          !(status === 409 && url.endsWith("/respond"))) {
        networkProblems.push(status + " " + url);
      }
    }
    if (message.method === "Page.loadEventFired" && pageLoaded) pageLoaded();
    if (!message.id || !pending.has(message.id)) return;
    const { resolve, reject } = pending.get(message.id);
    pending.delete(message.id);
    if (message.error) reject(new Error(message.error.message));
    else resolve(message.result);
  });
  const send = (method, params = {}, sessionId) => new Promise((resolve, reject) => {
    const requestId = ++id;
    pending.set(requestId, { resolve, reject });
    socket.send(JSON.stringify({ id: requestId, method, params, ...(sessionId ? { sessionId } : {}) }));
  });
  try {
    const context = await send("Target.createBrowserContext");
    const target = await send("Target.createTarget", { url: "about:blank", browserContextId: context.browserContextId });
    const { sessionId } = await send("Target.attachToTarget", { targetId: target.targetId, flatten: true });
    await send("Page.enable", {}, sessionId);
    await send("Runtime.enable", {}, sessionId);
    await send("Network.enable", {}, sessionId);
    await send("Emulation.setFocusEmulationEnabled", { enabled: true }, sessionId);
    const mobile = process.env.SUPPLIER_UI_MOBILE === "true";
    await send("Emulation.setDeviceMetricsOverride",
      { width: mobile ? 390 : 1280, height: mobile ? 844 : 900, deviceScaleFactor: 1, mobile }, sessionId);
    let loaded = new Promise(resolve => { pageLoaded = resolve; });
    await send("Page.navigate", { url: appUrl }, sessionId);
    await loaded;
    const evaluate = expression => send("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true }, sessionId);
    const outcome = await evaluate(`(${exerciseSupplierComments.toString()})()`);
    assert.equal(outcome.exceptionDetails, undefined, JSON.stringify(outcome.exceptionDetails));
    const result = outcome.result.value;
    loaded = new Promise(resolve => { pageLoaded = resolve; });
    await send("Page.reload", {}, sessionId);
    await loaded;
    const reloaded = await evaluate(`(${verifyAfterReload.toString()})(${JSON.stringify(result)})`);
    assert.equal(reloaded.exceptionDetails, undefined, JSON.stringify(reloaded.exceptionDetails));
    assert.equal(reloaded.result.value, true);

    const keyboardSetup = await evaluate(`(async () => {
      const created = await FFN.api("/api/supplies", { method: "POST", body: {
        supplierId: FFN.appState.data.suppliers[0].id,
        lines: [{ productId: FFN.appState.data.products[0].id, quantity: 1 }]
      }});
      await FFN.api("/api/supplies/" + created.id + "/send", { method: "POST" });
      await FFN.reload();
      document.querySelector('[data-action="supplier-response"][data-id="' + created.id + '"]').focus();
      return created.id;
    })()`);
    assert.equal(keyboardSetup.exceptionDetails, undefined, JSON.stringify(keyboardSetup.exceptionDetails));
    const keyboardId = keyboardSetup.result.value;
    const key = async (name, code) => {
      await send("Input.dispatchKeyEvent", { type: "keyDown", key: name, code: name, windowsVirtualKeyCode: code,
        ...(name === "Enter" ? { text: "\r", unmodifiedText: "\r" } : {}) }, sessionId);
      await send("Input.dispatchKeyEvent", { type: "keyUp", key: name, code: name, windowsVirtualKeyCode: code }, sessionId);
    };
    await key("Enter", 13);
    const focus = await evaluate(`({ id: document.activeElement.id, tag: document.activeElement.tagName,
      action: document.activeElement.dataset.action, open: document.getElementById("dialog-supplier-response").open })`);
    assert.equal(focus.result.value.id, "supplier-decision", JSON.stringify(focus.result.value));
    await key("Tab", 9);
    assert.equal((await evaluate("document.activeElement.id")).result.value, "supplier-comment");
    await send("Input.insertText", { text: "ответ с клавиатуры" }, sessionId);
    await key("Tab", 9);
    await key("Tab", 9);
    assert.equal((await evaluate("document.activeElement.type")).result.value, "submit");
    await key("Enter", 13);
    const keyboardResult = await evaluate(`(async () => {
      for (let i = 0; i < 500 && document.getElementById("dialog-supplier-response").open; i++)
        await new Promise(resolve => setTimeout(resolve, 10));
      return (await FFN.api("/api/supplies/${keyboardId}")).responseComment;
    })()`);
    assert.equal(keyboardResult.exceptionDetails, undefined, JSON.stringify(keyboardResult.exceptionDetails));
    assert.equal(keyboardResult.result.value, "ответ с клавиатуры");

    assert.deepEqual(exceptions, []);
    assert.deepEqual(consoleProblems, []);
    assert.deepEqual(networkProblems, []);
    assert.equal(statuses.filter(item => item.path.endsWith("/respond") && item.status === 200).length, 5);
    assert.equal(statuses.filter(item => item.path.endsWith("/respond") && item.status === 409).length, 1);
    console.log(JSON.stringify({ viewport: result.viewport, longCommentCardWidth: result.cardWidth,
      responsePosts: statuses.filter(item => item.path.endsWith("/respond")).length,
      expectedAnalytics503: statuses.filter(item => item.status === 503).length }));
  } finally {
    socket.close();
  }
});
