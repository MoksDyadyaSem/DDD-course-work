/* Навигация, диалоги и вызовы REST. */
(function (global) {
  "use strict";

  var countSnapshot = null;
  var countRequest = 0;

  function currentRoute() {
    var hash = (location.hash || "#overview").replace("#", "");
    return global.FFN.ROUTES[hash] ? hash : "overview";
  }

  function isMobileNav() {
    return window.matchMedia("(max-width: 860px)").matches;
  }

  function syncSidebarA11y() {
    var sidebar = document.getElementById("sidebar");
    var toggle = document.getElementById("menu-toggle");
    var overlay = document.getElementById("nav-overlay");
    var open = document.body.classList.contains("nav-open");
    if (!sidebar) return;
    if (!isMobileNav()) {
      document.body.classList.remove("nav-open");
      sidebar.removeAttribute("inert");
      sidebar.removeAttribute("aria-hidden");
      if (toggle) toggle.setAttribute("aria-expanded", "false");
      if (overlay) {
        overlay.setAttribute("aria-hidden", "true");
        overlay.setAttribute("tabindex", "-1");
      }
      return;
    }
    if (toggle) toggle.setAttribute("aria-expanded", open ? "true" : "false");
    if (overlay) overlay.setAttribute("tabindex", "-1");
    if (open) {
      sidebar.removeAttribute("inert");
      sidebar.setAttribute("aria-hidden", "false");
      if (overlay) overlay.removeAttribute("aria-hidden");
    } else {
      if (sidebar.contains(document.activeElement) && toggle) toggle.focus();
      sidebar.setAttribute("inert", "");
      sidebar.setAttribute("aria-hidden", "true");
      if (overlay) overlay.setAttribute("aria-hidden", "true");
    }
  }

  function setNavOpen(open) {
    document.body.classList.toggle("nav-open", open && isMobileNav());
    syncSidebarA11y();
    var toggle = document.getElementById("menu-toggle");
    if (open && isMobileNav()) {
      var first = document.querySelector("#sidebar a");
      if (first) first.focus();
    } else if (!open && isMobileNav() && toggle) {
      toggle.focus();
    }
  }

  function openDialog(id) {
    var dialog = document.getElementById(id);
    if (dialog && typeof dialog.showModal === "function") dialog.showModal();
  }

  function closeDialog(id) {
    var dialog = document.getElementById(id);
    if (dialog && dialog.open) dialog.close();
  }

  function setDialogStatus(id, message) {
    var node = document.getElementById(id);
    if (node) node.textContent = message || "";
  }

  function option(value, label) {
    var el = document.createElement("option");
    el.value = value;
    el.textContent = label;
    return el;
  }

  function productSelect(products, selected) {
    var select = document.createElement("select");
    select.required = true;
    select.dataset.field = "productId";
    (products || []).forEach(function (item) {
      select.appendChild(option(item.id, item.name + " (" + item.unit + ")"));
    });
    if (selected) select.value = String(selected);
    return select;
  }

  function addSupplyLine(hostId, products, line) {
    var host = document.getElementById(hostId);
    var row = document.createElement("div");
    row.className = "line-row";
    var productField = document.createElement("div");
    productField.className = "field";
    var productLabel = document.createElement("label");
    productLabel.textContent = "Продукт";
    productField.appendChild(productLabel);
    productField.appendChild(productSelect(products, line && line.productId));
    var qtyField = document.createElement("div");
    qtyField.className = "field";
    var qtyLabel = document.createElement("label");
    qtyLabel.textContent = "Количество";
    var qty = document.createElement("input");
    qty.type = "number";
    qty.min = "0.001";
    qty.step = "0.001";
    qty.required = true;
    qty.dataset.field = "quantity";
    if (line && line.quantity) qty.value = line.quantity;
    qtyField.appendChild(qtyLabel);
    qtyField.appendChild(qty);
    var remove = document.createElement("button");
    remove.type = "button";
    remove.className = "btn btn-ghost";
    remove.textContent = "Убрать";
    remove.addEventListener("click", function () { host.removeChild(row); });
    row.appendChild(productField);
    row.appendChild(qtyField);
    row.appendChild(remove);
    host.appendChild(row);
  }

  function readSupplyLines(hostId) {
    var lines = [];
    document.querySelectorAll("#" + hostId + " .line-row").forEach(function (row) {
      lines.push({
        productId: Number(row.querySelector("[data-field='productId']").value),
        quantity: Number(row.querySelector("[data-field='quantity']").value)
      });
    });
    return lines;
  }

  function fillCheckLines(supply) {
    var host = document.getElementById("check-lines");
    while (host.firstChild) host.removeChild(host.firstChild);
    var lines = (supply && supply.delivery && supply.delivery.lines) || [];
    lines.forEach(function (line) {
      var row = document.createElement("div");
      row.className = "field";
      row.dataset.lineId = line.id;
      var label = document.createElement("label");
      label.textContent = "Срок годности: " + (line.productName || ("линия " + line.id));
      var input = document.createElement("input");
      input.type = "date";
      input.dataset.field = "expiryDate";
      if (line.expiryDate) input.value = line.expiryDate;
      var hint = document.createElement("span");
      hint.className = "field-hint";
      hint.textContent = "Выберите дату в календаре";
      row.appendChild(label);
      row.appendChild(input);
      row.appendChild(hint);
      host.appendChild(row);
    });
  }

  function fillCountLines(item) {
    var host = document.getElementById("count-lines");
    while (host.firstChild) host.removeChild(host.firstChild);
    ((item && item.batches) || []).filter(function (batch) { return !batch.writtenOff; }).forEach(function (batch) {
      var row = document.createElement("div");
      row.className = "field";
      row.dataset.batchId = batch.id;
      var label = document.createElement("label");
      label.textContent = "Партия " + batch.id + ", срок " + (global.FFN.formatDateRu ? global.FFN.formatDateRu(batch.expiryDate) : batch.expiryDate) + ", учёт " + batch.quantity;
      var input = document.createElement("input");
      input.type = "number";
      input.min = "0";
      input.step = "0.001";
      input.required = true;
      input.value = batch.quantity;
      input.dataset.field = "countedQuantity";
      row.appendChild(label);
      row.appendChild(input);
      host.appendChild(row);
    });
  }

  function loadCountSnapshot() {
    var productId = document.getElementById("count-product").value;
    var request = ++countRequest;
    countSnapshot = null;
    fillCountLines(null);
    if (!productId) {
      setDialogStatus("dialog-count-status", "Выберите продукт для подсчёта.");
      return;
    }
    setDialogStatus("dialog-count-status", "Загружается снимок запаса.");
    global.FFN.api("/api/inventory/" + encodeURIComponent(productId)).then(function (item) {
      if (request !== countRequest || !document.getElementById("dialog-count").open ||
          document.getElementById("count-product").value !== productId) return;
      countSnapshot = { productId: productId, stockVersion: item.version };
      fillCountLines(item);
      setDialogStatus("dialog-count-status", "");
    }).catch(function (error) {
      if (request === countRequest && document.getElementById("dialog-count").open) {
        setDialogStatus("dialog-count-status", global.FFN.humanError(error));
      }
    });
  }

  function russianValidity(el) {
    if (!el || typeof el.setCustomValidity !== "function") return;
    el.setCustomValidity("");
    if (el.validity.valueMissing) el.setCustomValidity("Заполните это поле.");
    else if (el.validity.rangeUnderflow) el.setCustomValidity("Значение должно быть не меньше " + el.min + ".");
    else if (el.validity.rangeOverflow) el.setCustomValidity("Значение должно быть не больше " + el.max + ".");
    else if (el.validity.stepMismatch) el.setCustomValidity("Введите допустимое значение с шагом " + (el.step || "1") + ".");
    else if (el.validity.badInput || el.validity.typeMismatch) el.setCustomValidity("Введите корректное значение.");
  }

  function bindEvents() {
    document.addEventListener("invalid", function (event) {
      russianValidity(event.target);
    }, true);
    document.addEventListener("input", function (event) {
      if (event.target && typeof event.target.setCustomValidity === "function") {
        event.target.setCustomValidity("");
      }
    }, true);
    document.addEventListener("change", function (event) {
      if (event.target && typeof event.target.setCustomValidity === "function") {
        event.target.setCustomValidity("");
      }
    }, true);

    window.addEventListener("hashchange", function () {
      global.FFN.go(currentRoute());
      setNavOpen(false);
    });
    document.addEventListener("click", function (event) {
      var link = event.target.closest("[data-route]");
      if (!link) return;
      if (document.body.classList.contains("nav-open")) setNavOpen(false);
    });
    document.getElementById("menu-toggle").addEventListener("click", function () {
      setNavOpen(!document.body.classList.contains("nav-open"));
    });
    document.getElementById("nav-overlay").addEventListener("click", function () { setNavOpen(false); });
    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && document.body.classList.contains("nav-open")) setNavOpen(false);
    });
    window.addEventListener("resize", syncSidebarA11y);
    syncSidebarA11y();
    document.getElementById("btn-refresh").addEventListener("click", function () { global.FFN.reload(); });

    document.querySelectorAll("[data-close]").forEach(function (btn) {
      btn.addEventListener("click", function () { closeDialog(btn.getAttribute("data-close")); });
    });

    document.getElementById("supply-add-line").addEventListener("click", function () {
      addSupplyLine("supply-lines", global.FFN.appState.data.products);
    });
    document.getElementById("supply-edit-add-line").addEventListener("click", function () {
      addSupplyLine("supply-edit-lines", global.FFN.appState.data.products);
    });
    document.getElementById("count-product").addEventListener("change", function () {
      if (document.getElementById("dialog-count").open) loadCountSnapshot();
    });

    document.body.addEventListener("click", function (event) {
      var target = event.target.closest("[data-action]");
      if (!target || target.disabled) return;
      var action = target.getAttribute("data-action");
      var id = target.dataset.id;
      var api = global.FFN.api;
      var after = global.FFN.afterCommand;

      if (action === "open-supply-create" || action === "manager-supply") {
        var host = document.getElementById("supply-lines");
        while (host.firstChild) host.removeChild(host.firstChild);
        addSupplyLine("supply-lines", global.FFN.appState.data.products);
        setDialogStatus("dialog-supply-status", "");
        openDialog("dialog-supply-create");
        if (action === "manager-supply") location.hash = "#purchasing";
      }
      if (action === "edit-supply-lines") {
        var supply = global.FFN.findSupply(id);
        document.getElementById("supply-lines-id").value = id;
        var editHost = document.getElementById("supply-edit-lines");
        while (editHost.firstChild) editHost.removeChild(editHost.firstChild);
        ((supply && supply.lines) || []).forEach(function (line) {
          addSupplyLine("supply-edit-lines", global.FFN.appState.data.products, line);
        });
        openDialog("dialog-supply-lines");
      }
      if (action === "send-supply") after(api("/api/supplies/" + id + "/send", { method: "POST", body: { simulateFailure: false } }), "Заказ отправлен");
      if (action === "supplier-response") {
        if (document.getElementById("supplier-order-id").value !== id) {
          document.getElementById("form-supplier-response").reset();
        }
        document.getElementById("supplier-order-id").value = id;
        setDialogStatus("dialog-response-status", "");
        openDialog("dialog-supplier-response");
      }
      if (action === "dispatch") after(api("/api/supplies/" + id + "/dispatch", { method: "POST" }), "Отгрузка записана");
      if (action === "arrive") after(api("/api/supplies/" + id + "/arrive", { method: "POST" }), "Прибытие записано");
      if (action === "open-check") {
        document.getElementById("check-supply-id").value = id;
        fillCheckLines(global.FFN.findSupply(id));
        openDialog("dialog-check");
      }
      if (action === "accept") after(api("/api/supplies/" + id + "/accept", { method: "POST" }), "Поставка принята");
      if (action === "reject-delivery") after(api("/api/supplies/" + id + "/reject", { method: "POST" }), "Поставка отклонена");
      if (action === "return-request") after(api("/api/supplies/" + id + "/return-request", { method: "POST" }), "Возврат запрошен");
      if (action === "return-confirm") after(api("/api/supplies/" + id + "/return", { method: "POST" }), "Возврат подтверждён");
      if (action === "open-consume") openDialog("dialog-consume");
      if (action === "writeoff") after(api("/api/inventory/writeoff", { method: "POST" }), "Списание просрочки выполнено");
      if (action === "open-count") {
        openDialog("dialog-count");
        loadCountSnapshot();
      }
      if (action === "open-adjust") {
        if (global.FFN.appState.lastCount) document.getElementById("adjust-count-id").value = global.FFN.appState.lastCount.id;
        openDialog("dialog-adjust");
      }
      if (action === "ack-notice") after(api("/api/inventory/needs/" + id + "/ack", { method: "POST" }), "Сигнал отмечен");
      if (action === "create-order") after(api("/api/orders", { method: "POST" }), "Черновик создан");
      if (action === "open-add-item") {
        document.getElementById("order-item-order-id").value = id;
        document.getElementById("order-item-id").value = "";
        document.getElementById("order-dish-field").hidden = false;
        document.getElementById("order-dish").required = true;
        document.getElementById("order-qty").value = "1";
        openDialog("dialog-order-item");
      }
      if (action === "open-edit-item") {
        document.getElementById("order-item-order-id").value = id;
        document.getElementById("order-item-id").value = target.dataset.itemId;
        document.getElementById("order-dish-field").hidden = true;
        document.getElementById("order-dish").required = false;
        document.getElementById("order-dish").setCustomValidity("");
        document.getElementById("order-qty").value = target.dataset.qty || "1";
        openDialog("dialog-order-item");
      }
      if (action === "delete-item") after(api("/api/orders/" + id + "/items/" + target.dataset.itemId, { method: "DELETE" }), "Позиция удалена");
      if (action === "place-order") after(api("/api/orders/" + id + "/place", { method: "POST" }), "Заказ передан на кухню");
      if (action === "start-order") after(api("/api/orders/" + id + "/start", { method: "POST" }), "Приготовление начато");
      if (action === "prepare-item") after(api("/api/orders/" + id + "/items/" + target.dataset.itemId + "/prepare", { method: "POST" }), "Позиция отмечена готовой");
      if (action === "complete-order") after(api("/api/orders/" + id + "/complete", { method: "POST" }), "Заказ выдан");
      if (action === "cancel-order") {
        after(api("/api/orders/" + id + "/cancel", { method: "POST" }), function (payload) {
          return payload && payload.status === "CANCELLED" ? "Заказ отменён" : "Команда выполнена";
        });
      }
      if (action === "sync-retry") global.FFN.retrySync();
    });

    document.getElementById("form-supply-create").addEventListener("submit", function (event) {
      event.preventDefault();
      global.FFN.afterCommand(global.FFN.api("/api/supplies", {
        method: "POST",
        body: {
          supplierId: Number(document.getElementById("supply-supplier").value),
          lines: readSupplyLines("supply-lines")
        }
      }), "Черновик закупки создан").then(function (payload) {
        if (payload) closeDialog("dialog-supply-create");
        else setDialogStatus("dialog-supply-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    document.getElementById("form-supply-lines").addEventListener("submit", function (event) {
      event.preventDefault();
      var id = document.getElementById("supply-lines-id").value;
      global.FFN.afterCommand(global.FFN.api("/api/supplies/" + id + "/lines", {
        method: "PUT",
        body: { lines: readSupplyLines("supply-edit-lines") }
      }), "Состав черновика сохранён").then(function (payload) {
        if (payload) closeDialog("dialog-supply-lines");
        else setDialogStatus("dialog-supply-lines-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    document.getElementById("form-supplier-response").addEventListener("submit", function (event) {
      event.preventDefault();
      var id = document.getElementById("supplier-order-id").value;
      global.FFN.afterCommand(global.FFN.api("/api/supplies/" + id + "/respond", {
        method: "POST",
        body: {
          decision: document.getElementById("supplier-decision").value,
          comment: document.getElementById("supplier-comment").value
        }
      }), "Ответ поставщика записан").then(function (payload) {
        if (payload) closeDialog("dialog-supplier-response");
        else setDialogStatus("dialog-response-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    document.getElementById("form-check").addEventListener("submit", function (event) {
      event.preventDefault();
      var passed = document.getElementById("check-passed").value === "true";
      var lines = [];
      document.querySelectorAll("#check-lines [data-line-id]").forEach(function (row) {
        var expiry = row.querySelector("[data-field='expiryDate']").value;
        var line = { lineId: Number(row.dataset.lineId) };
        if (expiry) line.expiryDate = expiry;
        lines.push(line);
      });
      var id = document.getElementById("check-supply-id").value;
      global.FFN.afterCommand(global.FFN.api("/api/supplies/" + id + "/check", {
        method: "POST",
        body: { passed: passed, note: document.getElementById("check-note").value, lines: lines }
      }), "Проверка записана").then(function (payload) {
        if (payload) closeDialog("dialog-check");
        else setDialogStatus("dialog-check-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    ["consume-product", "consume-qty", "consume-reason"].forEach(function (id) {
      var field = document.getElementById(id);
      if (!field) return;
      field.addEventListener("input", function () { setDialogStatus("dialog-consume-status", ""); });
      field.addEventListener("change", function () { setDialogStatus("dialog-consume-status", ""); });
    });

    document.getElementById("form-consume").addEventListener("submit", function (event) {
      event.preventDefault();
      global.FFN.afterCommand(global.FFN.api("/api/inventory/consume", {
        method: "POST",
        body: {
          productId: Number(document.getElementById("consume-product").value),
          quantity: Number(document.getElementById("consume-qty").value),
          reason: document.getElementById("consume-reason").value
        }
      }), "Расход записан").then(function (payload) {
        if (payload) closeDialog("dialog-consume");
        else setDialogStatus("dialog-consume-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    document.getElementById("form-count").addEventListener("submit", function (event) {
      event.preventDefault();
      if (!countSnapshot || countSnapshot.productId !== document.getElementById("count-product").value) {
        setDialogStatus("dialog-count-status", "Выберите продукт и дождитесь снимка запаса.");
        return;
      }
      var lines = [];
      document.querySelectorAll("#count-lines [data-batch-id]").forEach(function (row) {
        lines.push({
          batchId: Number(row.dataset.batchId),
          countedQuantity: Number(row.querySelector("[data-field='countedQuantity']").value)
        });
      });
      global.FFN.afterCommand(global.FFN.api("/api/inventory/counts", {
        method: "POST",
        body: { productId: Number(countSnapshot.productId), stockVersion: countSnapshot.stockVersion, lines: lines }
      }), "Подсчёт записан").then(function (payload) {
        if (payload && payload.id) {
          global.FFN.appState.lastCount = payload;
          closeDialog("dialog-count");
          global.FFN.paint();
        } else {
          setDialogStatus("dialog-count-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
        }
      });
    });

    document.getElementById("form-adjust").addEventListener("submit", function (event) {
      event.preventDefault();
      var countId = document.getElementById("adjust-count-id").value;
      global.FFN.afterCommand(global.FFN.api("/api/inventory/counts/" + countId + "/adjust", { method: "POST" }), "Корректировка обработана")
        .then(function (payload) {
          if (payload) closeDialog("dialog-adjust");
          else setDialogStatus("dialog-adjust-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
        });
    });

    document.getElementById("form-order-item").addEventListener("submit", function (event) {
      event.preventDefault();
      var orderId = document.getElementById("order-item-order-id").value;
      var itemId = document.getElementById("order-item-id").value;
      var quantity = Number(document.getElementById("order-qty").value);
      var request = itemId
        ? global.FFN.api("/api/orders/" + orderId + "/items/" + itemId, { method: "PATCH", body: { quantity: quantity } })
        : global.FFN.api("/api/orders/" + orderId + "/items", { method: "POST", body: { dishId: Number(document.getElementById("order-dish").value), quantity: quantity } });
      global.FFN.afterCommand(request, "Позиция сохранена").then(function (payload) {
        if (payload) closeDialog("dialog-order-item");
        else setDialogStatus("dialog-order-item-status", global.FFN.appState.notice && global.FFN.appState.notice.message);
      });
    });

    document.getElementById("analytics-form").addEventListener("submit", function (event) {
      event.preventDefault();
      global.FFN.loadAnalytics(
        document.getElementById("analytics-from").value,
        document.getElementById("analytics-to").value
      );
    });
  }

  global.FFN = global.FFN || {};
  global.FFN.bindEvents = bindEvents;
  global.FFN.currentRoute = currentRoute;
})(window);
