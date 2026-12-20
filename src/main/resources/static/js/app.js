/* Загрузка контрактных REST-ресурсов и выполнение команд. */
(function (global) {
  "use strict";

  var api = global.FFN.api;
  var asList = global.FFN.asList;
  var analyticsRequest = 0;

  var state = {
    route: "overview",
    connection: "loading",
    lastError: null,
    notice: null,
    clock: null,
    sync: null,
    lastCount: null,
    overviewAnalytics: null,
    overviewAnalyticsError: null,
    analyticsError: null,
    analyticsErrorTitle: null,
    analyticsLoading: false,
    errors: {},
    data: {
      products: [],
      suppliers: [],
      menu: [],
      supplies: [],
      inventory: [],
      needs: [],
      orders: [],
      kitchen: [],
      ready: [],
      history: [],
      analytics: null
    }
  };

  function paint() { global.FFN.render(state); }

  function unitLabel(unit) {
    if (unit === "KG") return "кг";
    if (unit === "PCS") return "шт";
    if (unit === "L") return "л";
    return unit || "";
  }

  function humanError(error) {
    if (!error) return "Сервер приложения не ответил.";
    if (error.name === "TypeError" || error.message === "Failed to fetch") return "Сервер приложения не ответил.";
    if (error.code === "INSUFFICIENT_STOCK") {
      var details = error.details || (error.payload && error.payload.details) || {};
      var product = findProduct(details.productId);
      var unit = product ? unitLabel(product.unit) : "";
      var available = details.available;
      var requested = details.requested;
      var suffix = unit ? " " + unit : "";
      if (available !== undefined && available !== null) {
        return "Недостаточно пригодного запаса. Запрошено " + requested + suffix + ", доступно " + available + suffix + ".";
      }
    }
    return error.message || "Сервер приложения не ответил.";
  }

  function findProduct(productId) {
    var id = String(productId);
    var fromProducts = (state.data.products || []).filter(function (item) { return String(item.id) === id; })[0];
    if (fromProducts) return fromProducts;
    return (state.data.inventory || []).filter(function (item) { return String(item.productId) === id; })[0];
  }

  function loadSafe(key, promise, assign) {
    return promise.then(function (payload) {
      assign(payload);
      delete state.errors[key];
    }).catch(function (error) {
      state.errors[key] = humanError(error);
    });
  }

  function loadClock() {
    return api("/api/clock").then(function (payload) {
      state.clock = payload;
      var from = document.getElementById("analytics-from");
      var to = document.getElementById("analytics-to");
      if (payload.restaurantDate) {
        if (from && !from.value) from.value = payload.restaurantDate;
        if (to && !to.value) to.value = payload.restaurantDate;
      }
    }).catch(function () {
      state.clock = null;
    });
  }

  function loadCatalogs() {
    return Promise.all([
      loadSafe("products", api("/api/products"), function (payload) { state.data.products = asList(payload); }),
      loadSafe("suppliers", api("/api/suppliers"), function (payload) { state.data.suppliers = asList(payload); }),
      loadSafe("menu", api("/api/menu"), function (payload) { state.data.menu = asList(payload); })
    ]);
  }

  function rememberSync(payload) {
    state.sync = payload;
    if (payload.clickhouseAvailable === false) state.data.analytics = null;
  }

  function loadOperational() {
    return Promise.all([
      loadSafe("supplies", api("/api/supplies"), function (payload) { state.data.supplies = asList(payload); }),
      loadSafe("inventory", api("/api/inventory"), function (payload) { state.data.inventory = asList(payload); }),
      loadSafe("needs", api("/api/inventory/needs"), function (payload) { state.data.needs = asList(payload); }),
      loadSafe("orders", api("/api/orders"), function (payload) { state.data.orders = asList(payload); }),
      loadSafe("kitchen", api("/api/orders/kitchen"), function (payload) { state.data.kitchen = asList(payload); }),
      loadSafe("ready", api("/api/orders/ready"), function (payload) { state.data.ready = asList(payload); }),
      loadSafe("history", api("/api/orders/history"), function (payload) { state.data.history = asList(payload); }),
      loadSafe("sync", api("/api/analytics/sync"), rememberSync)
    ]);
  }

  function loadOverviewAnalytics() {
    if (!state.clock || !state.clock.restaurantDate) {
      state.overviewAnalytics = null;
      state.overviewAnalyticsError = "Дата ресторана недоступна, отчёт за сегодня не запрошен.";
      return Promise.resolve();
    }
    var date = state.clock.restaurantDate;
    return api("/api/analytics/completed-orders?from=" + encodeURIComponent(date) + "&to=" + encodeURIComponent(date))
      .then(function (payload) {
        state.overviewAnalytics = payload;
        state.overviewAnalyticsError = null;
      })
      .catch(function (error) {
        state.overviewAnalytics = null;
        state.overviewAnalyticsError = error.status === 503
          ? (humanError(error) || "Аналитика ClickHouse недоступна")
          : humanError(error);
      });
  }

  function operationalReady() {
    return !state.errors.supplies || !state.errors.inventory || !state.errors.orders || !!state.clock;
  }

  function reload() {
    state.connection = "loading";
    state.lastError = null;
    state.notice = null;
    paint();
    return loadClock()
      .then(loadCatalogs)
      .then(loadOperational)
      .then(loadOverviewAnalytics)
      .then(function () {
        if (operationalReady()) {
          state.connection = "ok";
        } else {
          state.connection = "error";
          state.lastError = state.errors.supplies || state.errors.inventory || state.errors.orders || "Сервер приложения не ответил.";
        }
        paint();
      })
      .catch(function (error) {
        state.connection = "error";
        state.lastError = humanError(error);
        paint();
      });
  }

  function go(route) {
    state.route = route;
    paint();
    if (state.connection === "ok") {
      reload();
    }
  }

  function afterCommand(promise, successTitle) {
    state.notice = null;
    return promise.then(function (payload) {
      return reload().then(function () {
        var title = typeof successTitle === "function" ? successTitle(payload) : successTitle;
        state.notice = {
          kind: "ok",
          title: title || "Команда выполнена",
          message: "Сервер вернул актуальное состояние."
        };
        paint();
        return payload;
      });
    }).catch(function (error) {
      state.notice = {
        kind: "error",
        title: error.status === 503 ? "Аналитика недоступна" : "Команда не выполнена",
        message: humanError(error)
      };
      paint();
      return null;
    });
  }

  function retrySync() {
    var before = state.sync ? {
      pendingCount: Number(state.sync.pendingCount || 0),
      failedCount: Number(state.sync.failedCount || 0),
      sentCount: Number(state.sync.sentCount || 0)
    } : { pendingCount: 0, failedCount: 0, sentCount: 0 };
    return api("/api/analytics/sync/retry", { method: "POST" })
      .then(function (payload) {
        return reload().then(function () {
          var sync = payload || state.sync || {};
          rememberSync(sync);
          var pending = Number(sync.pendingCount || 0);
          var failed = Number(sync.failedCount || 0);
          var sent = Number(sync.sentCount || 0);
          if (!sync.clickhouseAvailable) {
            state.notice = {
              kind: "error",
              title: "ClickHouse недоступен, повторить пока не удалось",
              message: "Очередь: ожидают " + pending + ", ошибки " + failed + "."
            };
          } else if (failed > 0) {
            state.notice = {
              kind: "error",
              title: "Часть событий доставки завершилась ошибкой",
              message: "Ошибок: " + failed + ". Ожидают: " + pending + "."
            };
          } else if (pending > 0) {
            state.notice = {
              kind: "sync",
              title: "Остались ожидающие события",
              message: "В очереди ещё " + pending + "."
            };
          } else if (before.pendingCount > 0 || before.failedCount > 0 || sent > before.sentCount) {
            state.notice = {
              kind: "ok",
              title: "Повторная доставка выполнена",
              message: "Ожидающих событий нет."
            };
          } else {
            state.notice = {
              kind: "ok",
              title: "Нет ожидающих событий",
              message: "Очередь доставки пуста."
            };
          }
          paint();
          return sync;
        });
      })
      .catch(function (error) {
        state.notice = {
          kind: "error",
          title: error.status === 503 || (state.sync && !state.sync.clickhouseAvailable)
            ? "ClickHouse недоступен, повторить пока не удалось"
            : "Повтор доставки не выполнен",
          message: humanError(error)
        };
        paint();
        return null;
      });
  }

  function clearAnalytics() {
    state.data.analytics = null;
    state.analyticsError = null;
    state.analyticsErrorTitle = null;
  }

  function resetAnalytics() {
    analyticsRequest += 1;
    state.analyticsLoading = false;
    clearAnalytics();
    paint();
  }

  function loadAnalytics(from, to) {
    var request = ++analyticsRequest;
    clearAnalytics();
    state.analyticsLoading = true;
    paint();
    return api("/api/analytics/completed-orders?from=" + encodeURIComponent(from) + "&to=" + encodeURIComponent(to))
      .then(function (payload) {
        if (request !== analyticsRequest) return;
        state.data.analytics = payload;
        if (state.sync) state.sync.clickhouseAvailable = true;
      })
      .catch(function (error) {
        if (request !== analyticsRequest) return;
        if (error.status === 503 && state.sync) state.sync.clickhouseAvailable = false;
        state.analyticsErrorTitle = error.status === 503 ? "ClickHouse недоступен" : "Не удалось получить отчёт";
        state.analyticsError = humanError(error);
      })
      .then(function () {
        if (request !== analyticsRequest) return;
        state.analyticsLoading = false;
        paint();
      });
  }

  function findSupply(id) {
    return (state.data.supplies || []).filter(function (item) { return String(item.id) === String(id); })[0];
  }

  function findInventory(productId) {
    return (state.data.inventory || []).filter(function (item) { return String(item.productId) === String(productId); })[0];
  }

  global.FFN.appState = state;
  global.FFN.reload = reload;
  global.FFN.go = go;
  global.FFN.afterCommand = afterCommand;
  global.FFN.retrySync = retrySync;
  global.FFN.loadAnalytics = loadAnalytics;
  global.FFN.resetAnalytics = resetAnalytics;
  global.FFN.findSupply = findSupply;
  global.FFN.findInventory = findInventory;
  global.FFN.humanError = humanError;
  global.FFN.paint = paint;

  function boot() {
    if (!location.hash) location.hash = "#overview";
    state.route = global.FFN.currentRoute();
    global.FFN.bindEvents();
    paint();
    reload();
    setInterval(function () {
      loadClock().then(function () { global.FFN.renderClock(state); });
    }, 30000);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", boot);
  else boot();
})(window);
