/* Отрисовка. Пользовательские и серверные строки только через textContent. */
(function (global) {
  "use strict";

  var ROUTES = {
    overview: { title: "Обзор" },
    purchasing: { title: "Закупки" },
    inventory: { title: "Склад" },
    orders: { title: "Заказы" },
    analytics: { title: "Аналитика" }
  };

  var openOrders = new Set();
  var numbers = new Intl.NumberFormat("ru-RU", { maximumFractionDigits: 2 });

  var STATUS_RU = {
    DRAFT: "Черновик",
    SENT: "Отправлен",
    CONFIRMED: "Подтверждён",
    REJECTED: "Отклонён",
    EXPECTED: "Ожидается",
    DISPATCHED: "Отгружена",
    ARRIVED: "Прибыла",
    CHECKED: "Проверена",
    ACCEPTED: "Принята",
    RETURN_REQUESTED: "Возврат запрошен",
    RETURNED: "Возвращена",
    CANCELLED: "Отменена",
    PLACED: "На кухне",
    COOKING: "Готовится",
    READY: "Готов",
    COMPLETED: "Выдан"
  };

  function $(id) { return document.getElementById(id); }

  function text(value, fallback) {
    if (value === null || value === undefined || value === "") return fallback || "—";
    return String(value);
  }

  function setText(id, value) {
    var node = $(id);
    if (node) node.textContent = value;
  }

  function clear(node) {
    while (node.firstChild) node.removeChild(node.firstChild);
  }

  function panel(title, message) {
    var box = document.createElement("div");
    box.className = "state-panel";
    var strong = document.createElement("strong");
    strong.textContent = title;
    var p = document.createElement("p");
    p.textContent = message;
    box.appendChild(strong);
    box.appendChild(p);
    return box;
  }

  function fill(id, title, message) {
    var host = $(id);
    if (!host) return;
    clear(host);
    host.appendChild(panel(title, message));
  }

  function statusLabel(status) {
    return STATUS_RU[status] || text(status);
  }

  function badge(status) {
    var span = document.createElement("span");
    var tone = "";
    if (status === "REJECTED" || status === "CANCELLED" || status === "RETURNED") tone = " badge-danger";
    else if (status === "READY" || status === "ACCEPTED" || status === "CONFIRMED" || status === "COMPLETED") tone = " badge-ok";
    else if (status === "DRAFT" || status === "EXPECTED" || status === "PLACED") tone = " badge-warn";
    span.className = "badge" + tone;
    span.textContent = statusLabel(status);
    return span;
  }

  function button(label, action, attrs, enabled) {
    var btn = document.createElement("button");
    btn.type = "button";
    btn.className = "btn btn-ghost";
    btn.textContent = label;
    btn.dataset.action = action;
    Object.keys(attrs || {}).forEach(function (key) { btn.dataset[key] = attrs[key]; });
    btn.disabled = !enabled;
    return btn;
  }

  function formatDateRu(value) {
    var raw = String(value || "");
    var match = raw.match(/^(\d{4})-(\d{2})-(\d{2})/);
    if (!match) return text(value);
    return match[3] + "." + match[2] + "." + match[1];
  }

  function dateCell(value) {
    var span = document.createElement("span");
    span.className = "date-value";
    span.textContent = formatDateRu(value);
    return span;
  }

  function table(headers, rows) {
    var wrap = document.createElement("div");
    wrap.className = "table-wrap";
    var tbl = document.createElement("table");
    tbl.className = "stack-table";
    var thead = document.createElement("thead");
    var hr = document.createElement("tr");
    headers.forEach(function (header) {
      var th = document.createElement("th");
      th.scope = "col";
      th.textContent = header;
      hr.appendChild(th);
    });
    thead.appendChild(hr);
    var tbody = document.createElement("tbody");
    rows.forEach(function (cells) {
      var tr = document.createElement("tr");
      cells.forEach(function (cell, index) {
        var td = document.createElement("td");
        td.setAttribute("data-label", headers[index] || "");
        if (cell && cell.nodeType) td.appendChild(cell);
        else td.textContent = text(cell);
        tr.appendChild(td);
      });
      tbody.appendChild(tr);
    });
    tbl.appendChild(thead);
    tbl.appendChild(tbody);
    wrap.appendChild(tbl);
    return wrap;
  }

  function sectionState(state, key) {
    if (state.connection === "loading") return { title: "Данные загружаются", message: "Список появится после ответа сервера." };
    if (state.errors[key]) return { title: "Не удалось загрузить", message: state.errors[key] };
    if (state.connection !== "ok") return { title: "Не удалось подключиться", message: state.lastError || "Сервер не вернул данные." };
    return null;
  }

  function renderRoute(route) {
    var meta = ROUTES[route] || ROUTES.overview;
    setText("page-title", meta.title);
    document.querySelectorAll("[data-view]").forEach(function (view) {
      view.hidden = view.getAttribute("data-view") !== route;
    });
    document.querySelectorAll("[data-route]").forEach(function (link) {
      if (link.getAttribute("data-route") === route) link.setAttribute("aria-current", "page");
      else link.removeAttribute("aria-current");
    });
  }

  function renderClock(state) {
    if (state.clock && state.clock.now) {
      var match = String(state.clock.now).match(/^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})/);
      var dateText = formatDateRu(state.clock.restaurantDate || (match && match[1]));
      var timeText = match ? match[2] : "";
      setText("clock-value", dateText + ", " + timeText + " МСК");
      $("clock-chip").title = "Часовой пояс " + text(state.clock.timezone, "Europe/Moscow") + ", дата ресторана " + dateText;
    } else {
      setText("clock-value", "Часы недоступны");
    }
  }

  function renderConnection(state) {
    var chip = $("conn-chip");
    var banner = $("status-banner");
    banner.hidden = false;
    if (state.connection === "loading") {
      chip.dataset.state = "loading";
      setText("conn-label", "Данные загружаются");
      banner.dataset.kind = "loading";
      setText("status-title", "Данные загружаются");
      setText("status-text", "Операционные сведения запрашиваются у сервера приложения.");
    } else if (state.connection === "ok") {
      var sync = state.sync || {};
      var pending = Number(sync.pendingCount || 0);
      var failed = Number(sync.failedCount || 0);
      var chDown = sync.clickhouseAvailable === false;
      chip.dataset.state = (chDown || pending > 0 || failed > 0) ? "delayed" : "ok";
      if (chDown) {
        setText("conn-label", "ClickHouse недоступен");
        banner.dataset.kind = "sync";
        setText("status-title", "Аналитика ClickHouse недоступна");
        setText("status-text", "Операционные данные доступны. Очередь: ожидают " + pending + ", ошибки " + failed + ".");
      } else if (pending > 0) {
        setText("conn-label", "Ожидают отправки: " + pending);
        banner.dataset.kind = "sync";
        setText("status-title", "Ожидают отправки: " + pending);
        setText("status-text", "Выдача сохранена. Отчёт ClickHouse догоняет очередь.");
      } else if (failed > 0) {
        setText("conn-label", "Ошибки доставки: " + failed);
        banner.dataset.kind = "sync";
        setText("status-title", "Есть ошибки доставки аналитики");
        setText("status-text", "Ошибок: " + failed + ". Можно повторить доставку.");
      } else {
        setText("conn-label", "Сервер доступен");
        banner.dataset.kind = "ok";
        setText("status-title", "Данные получены");
        setText("status-text", "Показаны сведения сервера приложения.");
        banner.hidden = true;
      }
    } else {
      chip.dataset.state = "error";
      setText("conn-label", "Не удалось подключиться");
      banner.dataset.kind = "error";
      setText("status-title", "Не удалось подключиться");
      setText("status-text", state.lastError || "Сервер приложения не ответил.");
    }
    if (state.notice) {
      banner.hidden = false;
      banner.dataset.kind = state.notice.kind || "error";
      setText("status-title", state.notice.title);
      setText("status-text", state.notice.message);
    }
  }

  function setEnabled(selector, enabled) {
    document.querySelectorAll(selector).forEach(function (node) { node.disabled = !enabled; });
  }

  function renderActions(state) {
    var ready = state.connection === "ok";
    setEnabled("[data-action='open-supply-create'], [data-action='open-consume'], [data-action='writeoff'], [data-action='open-count'], [data-action='open-adjust'], [data-action='manager-supply'], [data-action='create-order'], #sync-retry", ready);
    setEnabled("#analytics-submit", ready && !state.analyticsLoading);
    setText("purchasing-action-hint", ready ? "Команды уходят на сервер. Успех только после ответа API." : "Действия недоступны, пока нет данных сервера.");
    setText("inventory-action-hint", ready ? "Складские команды выполняет сервер, включая FEFO." : "Складские операции недоступны, пока нет данных сервера.");
  }

  function renderSync(state) {
    var ch = "Не удалось подключиться";
    var pending = ch;
    var failed = ch;
    var sent = ch;
    if (state.connection === "loading") {
      ch = pending = failed = sent = "Данные загружаются";
    } else if (state.sync) {
      ch = state.sync.clickhouseAvailable ? "Доступен" : "Недоступен";
      pending = text(state.sync.pendingCount, "0");
      failed = text(state.sync.failedCount, "0");
      sent = text(state.sync.sentCount, "0");
    } else if (state.errors.sync) {
      ch = pending = failed = sent = state.errors.sync;
    }
    setText("sync-ch", ch);
    setText("sync-pending", pending);
    setText("sync-failed", failed);
    setText("sync-ch-analytics", ch);
    var known = state.connection === "ok" && state.sync;
    setText("sync-pending-analytics", known ? pending : "—");
    setText("sync-failed-analytics", known ? failed : "—");
    setText("sync-sent-analytics", known ? sent : "—");
    var analyticsStatus = $("sync-ch-analytics");
    if (known) analyticsStatus.dataset.available = String(state.sync.clickhouseAvailable);
    else delete analyticsStatus.dataset.available;
  }

  function openSupplies(supplies) {
    return (supplies || []).filter(function (item) {
      if (item.status === "REJECTED") {
        return item.delivery && item.delivery.status !== "CANCELLED" && item.delivery.status !== "RETURNED";
      }
      if (item.status === "DRAFT" || item.status === "SENT") return true;
      if (item.status === "CONFIRMED") {
        var st = item.delivery && item.delivery.status;
        return st !== "ACCEPTED" && st !== "RETURNED" && st !== "CANCELLED";
      }
      return false;
    });
  }

  function liveBatches(inventory) {
    var rows = [];
    (inventory || []).forEach(function (item) {
      (item.batches || []).forEach(function (batch) {
        if (!batch.writtenOff && Number(batch.quantity) > 0) {
          rows.push({
            name: item.name,
            quantity: batch.quantity,
            expiryDate: batch.expiryDate,
            expired: batch.expired
          });
        }
      });
    });
    return rows;
  }

  function activeOrders(orders) {
    return (orders || []).filter(function (item) {
      return item.status === "DRAFT" || item.status === "PLACED" || item.status === "COOKING" || item.status === "READY";
    });
  }

  function renderOverview(state) {
    var wait = state.connection !== "ok";
    if (wait) {
      ["metric-purchases", "metric-batches", "metric-orders", "metric-critical"].forEach(function (id) { setText(id, "—"); });
    } else {
      setText("metric-purchases", state.errors.supplies ? "—" : String(openSupplies(state.data.supplies).length));
      setText("metric-batches", state.errors.inventory ? "—" : String(liveBatches(state.data.inventory).length));
      setText("metric-orders", state.errors.orders ? "—" : String(activeOrders(state.data.orders).length));
      setText("metric-critical", state.errors.needs ? "—" : String((state.data.needs || []).length));
    }

    renderOverviewList("overview-purchases", state, "supplies", openSupplies(state.data.supplies), ["id", "supplierName", "status"], ["Закупка", "Поставщик", "Статус"], "Открытых закупок нет");
    var batchHost = $("overview-batches");
    clear(batchHost);
    var batchWait = sectionState(state, "inventory");
    if (batchWait) batchHost.appendChild(panel(batchWait.title, batchWait.message));
    else {
      var batches = liveBatches(state.data.inventory);
      if (!batches.length) batchHost.appendChild(panel("Партий нет", "Сервер вернул пустой складской список."));
      else batchHost.appendChild(table(["Продукт", "Остаток", "Срок"], batches.map(function (row) {
        return [row.name, row.quantity, dateCell(row.expiryDate)];
      })));
    }
    renderOverviewList("overview-orders", state, "orders", activeOrders(state.data.orders), ["id", "status", "totalAmount"], ["Заказ", "Статус", "Сумма"], "Активных заказов нет");

    var analyticsHost = $("overview-analytics");
    clear(analyticsHost);
    if (state.overviewAnalyticsError) {
      analyticsHost.appendChild(panel("Отчёт недоступен", state.overviewAnalyticsError));
    } else if (!state.overviewAnalytics) {
      analyticsHost.appendChild(panel(state.connection === "loading" ? "Данные загружаются" : "Отчёт не получен", "Количество и сумма выданных заказов появятся после ответа ClickHouse."));
    } else {
      var box = document.createElement("div");
      var p1 = document.createElement("p");
      p1.textContent = "Количество выданных заказов: " + text(state.overviewAnalytics.completedOrderCount);
      var p2 = document.createElement("p");
      p2.textContent = text(state.overviewAnalytics.amountCaption, "Сумма выданных заказов") + ": " + text(state.overviewAnalytics.completedOrdersAmount);
      box.appendChild(p1);
      box.appendChild(p2);
      analyticsHost.appendChild(box);
    }
  }

  function renderOverviewList(id, state, errorKey, list, fields, headers, emptyTitle) {
    var host = $(id);
    clear(host);
    var wait = sectionState(state, errorKey);
    if (wait) {
      host.appendChild(panel(wait.title, wait.message));
      return;
    }
    if (!list.length) {
      host.appendChild(panel(emptyTitle, "Сервер вернул пустой список."));
      return;
    }
    host.appendChild(table(headers, list.map(function (item) {
      return fields.map(function (field) {
        return field === "status" ? badge(item.status) : item[field];
      });
    })));
  }

  function supplyActions(item, enabled) {
    var box = document.createElement("div");
    box.className = "toolbar";
    var delivery = item.delivery;
    if (item.status === "DRAFT") {
      box.appendChild(button("Состав", "edit-supply-lines", { id: item.id }, enabled));
      box.appendChild(button("Отправить", "send-supply", { id: item.id }, enabled));
    }
    if (item.status === "SENT") {
      box.appendChild(button("Ответ поставщика", "supplier-response", { id: item.id }, enabled));
    }
    if (item.status === "CONFIRMED" && delivery) {
      if (delivery.status === "EXPECTED") box.appendChild(button("Отгрузка", "dispatch", { id: item.id }, enabled));
      if (delivery.status === "DISPATCHED") box.appendChild(button("Прибытие", "arrive", { id: item.id }, enabled));
      if (delivery.status === "ARRIVED") box.appendChild(button("Проверка", "open-check", { id: item.id }, enabled));
      if (delivery.status === "CHECKED" && delivery.checkPassed === true) box.appendChild(button("Принять целиком", "accept", { id: item.id }, enabled));
      if (delivery.status === "CHECKED" && delivery.checkPassed === false) box.appendChild(button("Отклонить", "reject-delivery", { id: item.id }, enabled));
      if (delivery.status === "ACCEPTED") {
        var repeat = button("Проверить повтор приёмки", "accept", { id: item.id }, enabled);
        repeat.className = "btn btn-quiet";
        box.appendChild(repeat);
      }
    }
    if (delivery && delivery.status === "REJECTED") box.appendChild(button("Запросить возврат", "return-request", { id: item.id }, enabled));
    if (delivery && delivery.status === "RETURN_REQUESTED") box.appendChild(button("Подтвердить возврат", "return-confirm", { id: item.id }, enabled));
    return box;
  }

  function renderPurchasing(state) {
    var host = $("purchasing-list");
    clear(host);
    var wait = sectionState(state, "supplies");
    if (wait) {
      host.appendChild(panel(wait.title, wait.message));
      return;
    }
    var supplies = state.data.supplies || [];
    if (!supplies.length) {
      host.appendChild(panel("Закупок нет", "Создайте черновик после решения менеджера."));
      return;
    }
    supplies.forEach(function (item) {
      var card = document.createElement("article");
      card.className = "order-card";
      var title = document.createElement("h3");
      title.textContent = "Закупка " + text(item.id) + " · " + text(item.supplierName);
      card.appendChild(title);
      var orderStatus = document.createElement("p");
      orderStatus.textContent = "Заказ поставщику: " + statusLabel(item.status).toLowerCase();
      card.appendChild(orderStatus);
      card.appendChild(badge(item.status));
      if (item.responseComment) {
        var responseComment = document.createElement("p");
        responseComment.className = "response-comment";
        responseComment.textContent = "Комментарий поставщика: " + item.responseComment;
        card.appendChild(responseComment);
      }
      if (item.delivery) {
        var d = document.createElement("p");
        d.textContent = "Поставка: " + statusLabel(item.delivery.status).toLowerCase();
        card.appendChild(d);
        if (item.delivery.status === "ACCEPTED") {
          var note = document.createElement("p");
          note.className = "repeat-note";
          note.textContent = "Повторная приёмка не изменит остаток.";
          card.appendChild(note);
        }
      }
      (item.lines || []).forEach(function (line) {
        var p = document.createElement("p");
        p.textContent = text(line.productName) + " — " + text(line.quantity) + " " + text(line.unit, "");
        card.appendChild(p);
      });
      card.appendChild(supplyActions(item, state.connection === "ok"));
      host.appendChild(card);
    });
  }

  function renderInventory(state) {
    var stockHost = $("inventory-stock");
    var criticalHost = $("inventory-critical");
    clear(stockHost);
    clear(criticalHost);
    var wait = sectionState(state, "inventory");
    if (wait) stockHost.appendChild(panel(wait.title, wait.message));
    else if (!(state.data.inventory || []).length) stockHost.appendChild(panel("Запасов нет", "Сервер вернул пустой склад."));
    else {
      var rows = [];
      state.data.inventory.forEach(function (item) {
        var batches = item.batches || [];
        if (!batches.length) rows.push([item.name, "—", item.usableQuantity, "—", item.version, item.critical ? "ниже порога" : "норма"]);
        batches.forEach(function (batch) {
          rows.push([
            item.name,
            batch.id,
            batch.quantity,
            dateCell(batch.expiryDate),
            item.version,
            batch.writtenOff ? "списана" : (batch.expired ? "просрочена" : (batch.usable ? "годна" : "недоступна"))
          ]);
        });
      });
      stockHost.appendChild(table(["Продукт", "Партия", "Количество", "Срок", "Версия", "Пригодность"], rows));
    }

    var needWait = sectionState(state, "needs");
    if (needWait) criticalHost.appendChild(panel(needWait.title, needWait.message));
    else if (!(state.data.needs || []).length) criticalHost.appendChild(panel("Критических остатков нет", "Сервер не сообщил о позициях ниже порога."));
    else {
      state.data.needs.forEach(function (item) {
        var row = document.createElement("div");
        row.className = "order-card";
        var p = document.createElement("p");
        p.textContent = text(item.name) + ": доступно " + text(item.usableQuantity) + " " + text(item.unit, "") + ", порог " + text(item.criticalThreshold);
        row.appendChild(p);
        if (item.noticeId) {
          row.appendChild(button("Отметить сигнал просмотренным", "ack-notice", { id: item.noticeId }, state.connection === "ok"));
        }
        criticalHost.appendChild(row);
      });
    }

    if (state.lastCount) {
      var counted = (state.data.inventory || []).filter(function (item) {
        return String(item.productId) === String(state.lastCount.productId);
      })[0];
      var productName = counted && counted.name ? counted.name : ("продукт № " + text(state.lastCount.productId));
      setText("last-count-note", "Последний подсчёт № " + state.lastCount.id + " по продукту «" + productName + "», версия " + state.lastCount.stockVersion + ".");
    }
  }

  function orderActions(order, enabled) {
    var box = document.createElement("div");
    box.className = "toolbar";
    if (order.status === "DRAFT") {
      box.appendChild(button("Добавить позицию", "open-add-item", { id: order.id }, enabled));
      box.appendChild(button("На кухню", "place-order", { id: order.id }, enabled));
      box.appendChild(button("Отменить", "cancel-order", { id: order.id }, enabled));
    }
    if (order.status === "PLACED") {
      box.appendChild(button("Начать приготовление", "start-order", { id: order.id }, enabled));
      box.appendChild(button("Отменить", "cancel-order", { id: order.id }, enabled));
    }
    if (order.status === "COOKING") {
      var cookingNote = document.createElement("p");
      cookingNote.className = "card-note";
      cookingNote.textContent = "Отмена недоступна: приготовление уже начато.";
      box.appendChild(cookingNote);
    }
    if (order.status === "READY") {
      box.appendChild(button("Выдать", "complete-order", { id: order.id }, enabled));
      var readyNote = document.createElement("p");
      readyNote.className = "card-note";
      readyNote.textContent = "Отмена недоступна: заказ уже готов к выдаче.";
      box.appendChild(readyNote);
    }
    if (order.status === "COMPLETED") {
      var doneNote = document.createElement("p");
      doneNote.className = "card-note";
      doneNote.textContent = "Заказ выдан, отмена недоступна.";
      box.appendChild(doneNote);
    }
    return box;
  }

  function renderOrderItem(order, item, enabled) {
    var row = document.createElement("li");
    row.className = "order-item";
    var name = document.createElement("span");
    name.textContent = text(item.dishName) + " × " + text(item.quantity) + (item.prepared ? " · готово" : "");
    row.appendChild(name);
    if (order.status === "DRAFT") {
      row.appendChild(button("Изменить", "open-edit-item", { id: order.id, itemId: item.id, qty: item.quantity }, enabled));
      row.appendChild(button("Удалить", "delete-item", { id: order.id, itemId: item.id }, enabled));
    }
    if (order.status === "COOKING" && !item.prepared) {
      row.appendChild(button("Отметить готовым", "prepare-item", { id: order.id, itemId: item.id }, enabled));
    }
    return row;
  }

  function renderOrderRow(order, enabled, kitchenOrder) {
    var items = order.items || [];
    var row = document.createElement("details");
    row.className = "order-row";
    row.dataset.orderId = String(order.id);
    row.open = openOrders.has(row.dataset.orderId);

    var summary = document.createElement("summary");
    summary.className = "order-summary";
    var number = document.createElement("strong");
    number.className = "order-number";
    number.textContent = "№ " + text(order.id);
    summary.appendChild(number);

    var brief = document.createElement("span");
    brief.className = "order-brief";
    var preview = document.createElement("span");
    preview.className = "order-preview";
    preview.textContent = items.slice(0, 2).map(function (item) {
      return text(item.dishName) + (item.quantity > 1 ? " × " + item.quantity : "");
    }).join(", ") || "Без позиций";
    if (items.length > 2) preview.textContent += " и ещё " + (items.length - 2);
    brief.appendChild(preview);

    var progress = document.createElement("span");
    progress.className = "order-progress";
    if (kitchenOrder) {
      var prepared = items.filter(function (item) { return item.prepared; }).length;
      progress.textContent = "Готовность: " + prepared + " из " + items.length;
    } else {
      progress.textContent = order.status === "CANCELLED" ? "Отменён" : statusLabel(order.status);
    }
    brief.appendChild(progress);
    summary.appendChild(brief);
    row.appendChild(summary);

    var details = document.createElement("div");
    details.className = "order-details";
    if (items.length) {
      var list = document.createElement("ul");
      list.className = "order-items";
      items.forEach(function (item) { list.appendChild(renderOrderItem(order, item, enabled)); });
      details.appendChild(list);
    }
    var total = document.createElement("p");
    total.className = "order-total";
    total.textContent = "Сумма заказа: " + numbers.format(order.totalAmount) + " ₽";
    details.appendChild(total);
    details.appendChild(orderActions(order, enabled));
    row.appendChild(details);
    return row;
  }

  function fillOrderGroup(id, state, resource, orders, emptyText, kitchenOrder) {
    var host = $(id);
    clear(host);
    var wait = sectionState(state, resource);
    if (kitchenOrder) setText(id + "-count", wait ? "" : orders.length);
    if (wait || !orders.length) {
      var message = document.createElement("p");
      message.className = "order-empty";
      message.textContent = wait ? wait.title + ". " + wait.message : emptyText;
      host.appendChild(message);
      return;
    }
    orders.forEach(function (order) {
      host.appendChild(renderOrderRow(order, resource !== "history" && state.connection === "ok", kitchenOrder));
    });
  }

  function renderOrders(state) {
    $("view-orders").querySelectorAll(".order-row").forEach(function (row) {
      if (row.open) openOrders.add(row.dataset.orderId);
      else openOrders.delete(row.dataset.orderId);
    });
    var drafts = state.data.orders.filter(function (order) { return order.status === "DRAFT"; });
    var placed = state.data.kitchen.filter(function (order) { return order.status === "PLACED"; });
    var cooking = state.data.kitchen.filter(function (order) { return order.status === "COOKING"; });
    fillOrderGroup("orders-list", state, "orders", drafts, "Черновиков пока нет.", false);
    fillOrderGroup("kitchen-placed", state, "kitchen", placed, "Заказы ещё не переданы.", true);
    fillOrderGroup("kitchen-cooking", state, "kitchen", cooking, "Заказов в работе нет.", true);
    fillOrderGroup("kitchen-ready", state, "ready", state.data.ready, "Готовых заказов пока нет.", true);
    fillOrderGroup("orders-history", state, "history", state.data.history, "Выданных и отменённых заказов пока нет.", false);
  }

  function renderAnalytics(state) {
    var status = $("analytics-state");
    var unavailable = state.sync && state.sync.clickhouseAvailable === false;
    var error = state.analyticsError || unavailable || state.connection === "error";
    var stats = state.data.analytics;
    var showReport = state.connection === "ok" && !state.analyticsLoading && !error && stats;
    $("analytics-result").hidden = !showReport;

    status.dataset.kind = error ? "error" : "info";
    if (state.analyticsLoading) {
      status.textContent = "Запрашивается отчёт.";
    } else if (state.analyticsError) {
      status.textContent = state.analyticsErrorTitle + ". " + state.analyticsError;
    } else if (state.connection === "error") {
      status.textContent = "Связь с сервером недоступна.";
    } else if (unavailable) {
      status.textContent = "ClickHouse недоступен. Запросите отчёт после восстановления.";
    } else if (showReport) {
      setText("analytics-count", numbers.format(stats.completedOrderCount));
      setText("analytics-amount", numbers.format(stats.completedOrdersAmount) + " ₽");
      setText("analytics-amount-caption", text(stats.amountCaption, "Сумма выданных заказов"));
      status.textContent = "Период с " + formatDateRu(stats.from) + " по " + formatDateRu(stats.to) + " включительно.";
    } else {
      status.textContent = "Выберите период и запросите отчёт.";
    }
  }

  function fillSelect(select, items, valueKey, labelFn) {
    if (!select) return;
    var wasInitialized = select.dataset.catalogInitialized === "true";
    var selectedValue = select.value;
    clear(select);
    (items || []).forEach(function (item) {
      var option = document.createElement("option");
      option.value = item[valueKey];
      option.textContent = labelFn(item);
      select.appendChild(option);
    });
    if (wasInitialized) select.value = selectedValue;
    if (select.value !== selectedValue) select.setCustomValidity("");
    if (select.options.length) select.dataset.catalogInitialized = "true";
  }

  function renderCatalogs(state) {
    fillSelect($("supply-supplier"), state.data.suppliers, "id", function (item) { return item.name; });
    fillSelect($("consume-product"), state.data.products, "id", function (item) { return item.name + " (" + item.unit + ")"; });
    fillSelect($("count-product"), state.data.products, "id", function (item) { return item.name; });
    fillSelect($("order-dish"), state.data.menu, "id", function (item) { return item.name + " · " + item.price; });
  }

  function render(state) {
    renderRoute(state.route);
    renderClock(state);
    renderConnection(state);
    renderActions(state);
    renderSync(state);
    renderCatalogs(state);
    renderOverview(state);
    renderPurchasing(state);
    renderInventory(state);
    renderOrders(state);
    renderAnalytics(state);
  }

  global.FFN = global.FFN || {};
  global.FFN.ROUTES = ROUTES;
  global.FFN.render = render;
  global.FFN.renderClock = renderClock;
  global.FFN.statusLabel = statusLabel;
  global.FFN.formatDateRu = formatDateRu;
})(window);
