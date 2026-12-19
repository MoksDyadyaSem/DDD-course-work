// Run against an application and Chrome with a DevTools endpoint; no npm packages required.
import assert from "node:assert/strict";
import test from "node:test";

function installFixtures() {
  const products = [
    { id: 1, name: "Первый", unit: "KG" },
    { id: 2, name: "Второй", unit: "KG" }
  ];
  const state = window.__test = {
    products: products.slice(),
    suppliers: [{ id: 1, name: "Первый" }, { id: 2, name: "Второй" }],
    menu: [{ id: 1, name: "Первое", price: 10 }, { id: 2, name: "Второе", price: 20 }],
    version: 10,
    clockRequests: 0,
    requests: [],
    delayFirstSnapshot: false,
    failSnapshot: false
  };
  const originalInterval = window.setInterval;
  window.setInterval = function (callback, delay) {
    if (delay === 30000) { window.__clockTick = callback; return 0; }
    return originalInterval.apply(this, arguments);
  };
  const inventory = (id) => ({
    productId: id, name: id === 1 ? "Первый" : "Второй", unit: "KG",
    version: id === 1 ? 5 : state.version, usableQuantity: 7, onHandQuantity: 7,
    criticalThreshold: 1, critical: false,
    batches: [{ id: id === 1 ? 11 : 22, quantity: 7, expiryDate: "2099-12-31", writtenOff: false, usable: true }]
  });
  window.fetch = async function (input, options) {
    const url = new URL(input, location.href);
    const path = url.pathname;
    const method = (options && options.method) || "GET";
    const body = options && options.body ? JSON.parse(options.body) : null;
    state.requests.push({ path, method, body });
    let result = [], status = 200;
    if (path === "/api/clock") {
      state.clockRequests++;
      result = { now: "2026-12-19T17:00:00+03:00", restaurantDate: "2026-12-19", timezone: "Europe/Moscow" };
    } else if (path === "/api/products") result = state.products;
    else if (path === "/api/suppliers") result = state.suppliers;
    else if (path === "/api/menu") result = state.menu;
    else if (path === "/api/inventory") result = [inventory(1), inventory(2)];
    else if (path === "/api/inventory/1" || path === "/api/inventory/2") {
      const id = Number(path.slice(-1));
      const snapshot = inventory(id);
      if (id === 1 && state.delayFirstSnapshot) await new Promise(resolve => setTimeout(resolve, 150));
      if (state.failSnapshot) {
        status = 503;
        result = { code: "UNAVAILABLE", message: "Снимок недоступен." };
      } else result = snapshot;
    } else if (path === "/api/inventory/counts" && method === "POST") {
      status = body.stockVersion === state.version ? 201 : 409;
      result = status === 201 ? { id: 1, productId: body.productId, stockVersion: body.stockVersion }
        : { code: "STALE_INVENTORY_COUNT", message: "Запас изменился, повторите подсчёт." };
    } else if (path === "/api/inventory/consume" && method === "POST") result = inventory(body.productId);
    else if (path === "/api/inventory/needs") result = { items: [] };
    else if (path === "/api/analytics/sync") result = { clickhouseAvailable: true };
    else if (path === "/api/analytics/completed-orders") result = { completedOrderCount: 0, completedOrdersAmount: 0 };
    return new Response(JSON.stringify(result), { status, headers: { "Content-Type": "application/json" } });
  };
}

async function exerciseInterface() {
  const wait = async (check) => {
    for (let i = 0; i < 300; i++) {
      if (check()) return;
      await new Promise(resolve => setTimeout(resolve, 10));
    }
    throw new Error("Timeout waiting for UI state");
  };
  const check = (condition, message) => { if (!condition) throw new Error(message); };
  const byId = id => document.getElementById(id);
  const select = (id, value) => {
    byId(id).value = value;
    byId(id).dispatchEvent(new Event("change", { bubbles: true }));
  };
  await wait(() => window.FFN && FFN.appState.connection === "ok" && window.__clockTick);

  for (const id of ["consume-product", "count-product", "supply-supplier", "order-dish"]) select(id, "2");
  const beforeClock = __test.clockRequests;
  FFN.paint();
  __clockTick();
  await wait(() => __test.clockRequests > beforeClock);
  await new Promise(resolve => setTimeout(resolve, 30));
  for (const id of ["consume-product", "count-product", "supply-supplier", "order-dish"]) {
    check(byId(id).value === "2", id + " changed on repaint");
  }
  document.querySelector("[data-action='open-supply-create']").click();
  const supplyLine = byId("supply-lines").querySelector(".line-row");
  supplyLine.querySelector("[data-field='productId']").value = "2";
  supplyLine.querySelector("[data-field='quantity']").value = "3";
  byId("form-supply-create").requestSubmit();
  await wait(() => !byId("dialog-supply-create").open);
  const supply = __test.requests.find(r => r.path === "/api/supplies" && r.method === "POST");
  check(supply.body.supplierId === 2 && supply.body.lines[0].productId === 2 &&
    supply.body.lines[0].quantity === 3, "supply sent the wrong selection");
  const orderButton = document.createElement("button");
  orderButton.dataset.action = "open-add-item";
  orderButton.dataset.id = "1";
  document.body.appendChild(orderButton);
  orderButton.click();
  byId("form-order-item").requestSubmit();
  await wait(() => !byId("dialog-order-item").open);
  const addItem = __test.requests.find(r => r.path === "/api/orders/1/items" && r.method === "POST");
  check(addItem.body.dishId === 2 && addItem.body.quantity === 1, "order sent the wrong dish");
  orderButton.dataset.action = "open-edit-item";
  orderButton.dataset.itemId = "5";
  orderButton.dataset.qty = "3";
  orderButton.click();
  byId("form-order-item").requestSubmit();
  await wait(() => !byId("dialog-order-item").open);
  const editItem = __test.requests.find(r => r.path === "/api/orders/1/items/5" && r.method === "PATCH");
  check(editItem.body.quantity === 3 && !("dishId" in editItem.body), "order edit sent the wrong payload");
  byId("consume-qty").value = "1";
  document.querySelector("[data-action='open-consume']").click();
  byId("form-consume").requestSubmit();
  await wait(() => __test.requests.some(r => r.path === "/api/inventory/consume"));
  check(__test.requests.find(r => r.path === "/api/inventory/consume").body.productId === 2,
    "consume sent the wrong product");
  await wait(() => !byId("dialog-consume").open);

  document.querySelector("[data-action='open-count']").click();
  await wait(() => byId("count-lines").querySelector("[data-batch-id='22']"));
  byId("count-lines").querySelector("input").value = "6.5";
  __test.version = 11;
  await FFN.reload();
  check(byId("count-lines").querySelector("input").value === "6.5", "repaint erased count input");
  byId("form-count").requestSubmit();
  await wait(() => byId("dialog-count-status").textContent.includes("повторите подсчёт"));
  const count = __test.requests.find(r => r.path === "/api/inventory/counts" && r.method === "POST");
  check(count.body.productId === 2 && count.body.stockVersion === 10 &&
    count.body.lines[0].batchId === 22 && count.body.lines[0].countedQuantity === 6.5,
    "count did not send the original product, quantities and version");

  __test.products = __test.products.filter(p => p.id !== 2);
  __test.suppliers = __test.suppliers.filter(p => p.id !== 2);
  __test.menu = __test.menu.filter(p => p.id !== 2);
  await FFN.reload();
  for (const id of ["consume-product", "count-product", "supply-supplier", "order-dish"]) {
    check(byId(id).value === "", id + " silently selected a replacement");
  }
  check(!byId("count-product").checkValidity(), "missing product is not required");
  check(!byId("consume-product").checkValidity(), "missing consumption product is not required");
  check(!byId("supply-supplier").checkValidity(), "missing supplier is not required");
  byId("dialog-count").close();
  const button = document.createElement("button");
  button.dataset.action = "open-add-item";
  button.dataset.id = "1";
  document.body.appendChild(button);
  button.click();
  check(!byId("order-dish").checkValidity(), "missing dish is not required");
  byId("dialog-order-item").close();
  button.dataset.action = "open-edit-item";
  button.dataset.itemId = "1";
  button.dataset.qty = "1";
  button.click();
  check(byId("form-order-item").checkValidity(), "hidden dish blocks editing an existing order item");
  byId("dialog-order-item").close();

  __test.products = [];
  await FFN.reload();
  __test.products = [{ id: 1, name: "Первый", unit: "KG" }, { id: 2, name: "Второй", unit: "KG" }];
  await FFN.reload();
  check(byId("count-product").value === "", "empty catalogue restoration silently chose a product");

  __test.delayFirstSnapshot = true;
  select("count-product", "1");
  document.querySelector("[data-action='open-count']").click();
  select("count-product", "2");
  await wait(() => byId("count-lines").querySelector("[data-batch-id='22']"));
  await new Promise(resolve => setTimeout(resolve, 200));
  check(byId("count-lines").querySelector("[data-batch-id='22']"), "late response replaced selected product snapshot");
  __test.delayFirstSnapshot = false;
  __test.failSnapshot = true;
  select("count-product", "1");
  await wait(() => byId("dialog-count-status").textContent.includes("Снимок недоступен"));
  const countPosts = __test.requests.filter(r => r.path === "/api/inventory/counts" && r.method === "POST").length;
  byId("form-count").requestSubmit();
  check(__test.requests.filter(r => r.path === "/api/inventory/counts" && r.method === "POST").length === countPosts,
    "count was submitted without a snapshot");
  __test.failSnapshot = false;
  select("count-product", "2");
  await wait(() => byId("count-lines").querySelector("[data-batch-id='22']"));
  byId("dialog-count").close();
  __test.menu = [];
  await FFN.reload();
  delete byId("order-dish").dataset.catalogInitialized;
  button.dataset.action = "open-add-item";
  button.click();
  check(!byId("order-dish").checkValidity(), "empty menu should be invalid");
  __test.menu = [{ id: 1, name: "Первое", price: 10 }];
  await FFN.reload();
  check(byId("order-dish").value === "1" && byId("order-dish").checkValidity(),
    "newly populated menu remains invalid after selection");
  return { selections: 4, staleVersion: count.body.stockVersion, consumptionProduct: 2, missingOptions: 4 };
}

test("inventory forms preserve selections and the counted snapshot", async () => {
  const browserUrl = process.env.CHROME_CDP_URL || "http://127.0.0.1:9223";
  const appUrl = process.env.INVENTORY_UI_URL || "http://127.0.0.1:45592/#inventory";
  const version = await (await fetch(browserUrl + "/json/version")).json();
  const socket = new WebSocket(version.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => {
    socket.addEventListener("open", resolve, { once: true });
    socket.addEventListener("error", reject, { once: true });
  });
  let id = 0;
  let pageLoaded;
  const loaded = new Promise(resolve => { pageLoaded = resolve; });
  const pending = new Map(), exceptions = [], consoleProblems = [], networkProblems = [];
  socket.addEventListener("message", event => {
    const message = JSON.parse(event.data);
    if (message.method === "Runtime.exceptionThrown") exceptions.push(message.params.exceptionDetails.text);
    if (message.method === "Runtime.consoleAPICalled" && ["error", "warning"].includes(message.params.type)) {
      consoleProblems.push(message.params.args.map(arg => arg.value || arg.description).join(" "));
    }
    if (message.method === "Network.loadingFailed" && !message.params.canceled) {
      networkProblems.push(message.params.errorText);
    }
    if (message.method === "Network.responseReceived" && message.params.response.status >= 400) {
      networkProblems.push(String(message.params.response.status) + " " + message.params.response.url);
    }
    if (message.method === "Page.loadEventFired") pageLoaded();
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
    if (process.env.INVENTORY_UI_MOBILE === "true") {
      await send("Emulation.setDeviceMetricsOverride",
        { width: 390, height: 844, deviceScaleFactor: 1, mobile: true }, sessionId);
    }
    await send("Page.addScriptToEvaluateOnNewDocument", { source: `(${installFixtures.toString()})()` }, sessionId);
    await send("Page.navigate", { url: appUrl }, sessionId);
    await loaded;
    const outcome = await send("Runtime.evaluate", {
      expression: `(${exerciseInterface.toString()})()`,
      awaitPromise: true, returnByValue: true
    }, sessionId);
    assert.equal(outcome.exceptionDetails, undefined, JSON.stringify(outcome.exceptionDetails));
    assert.deepEqual(outcome.result.value, { selections: 4, staleVersion: 10, consumptionProduct: 2, missingOptions: 4 });
    assert.deepEqual(exceptions, []);
    assert.deepEqual(consoleProblems, []);
    assert.deepEqual(networkProblems, []);
  } finally {
    socket.close();
  }
});
