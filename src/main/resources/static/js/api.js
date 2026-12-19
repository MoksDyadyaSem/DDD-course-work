/* Same-origin REST по контракту FastFood Network. */
(function (global) {
  "use strict";

  var STATUS_FALLBACK = {
    400: "Некорректный запрос",
    403: "Изменяющий запрос отклонён",
    404: "Объект не найден",
    409: "Операция отклонена правилом предметной области",
    503: "Аналитика ClickHouse недоступна",
    500: "Внутренняя ошибка сервера"
  };

  function looksEnglish(text) {
    return /^(not found|bad request|forbidden|conflict|internal server error|failed to fetch)$/i.test(String(text || "").trim());
  }

  function russianMessage(status, payload) {
    var raw = payload && (payload.message || payload.error);
    if (raw && !looksEnglish(raw)) {
      return String(raw);
    }
    return STATUS_FALLBACK[status] || ("Запрос завершился с кодом " + status);
  }

  function api(path, options) {
    var opts = options || {};
    var headers = { Accept: "application/json" };
    if (opts.body !== undefined && opts.body !== null) {
      headers["Content-Type"] = "application/json";
    }
    if (opts.headers) {
      Object.keys(opts.headers).forEach(function (key) {
        headers[key] = opts.headers[key];
      });
    }

    return fetch(path, {
      method: opts.method || "GET",
      credentials: "same-origin",
      headers: headers,
      body: opts.body !== undefined && opts.body !== null ? JSON.stringify(opts.body) : undefined
    }).then(function (response) {
      var contentType = response.headers.get("content-type") || "";
      var parse = contentType.indexOf("application/json") !== -1
        ? response.json().catch(function () { return {}; })
        : response.text().then(function (text) {
            return text ? { message: text } : {};
          });

      return parse.then(function (payload) {
        if (!response.ok) {
          var error = new Error(russianMessage(response.status, payload));
          error.status = response.status;
          error.code = payload && payload.code;
          error.details = payload && payload.details;
          error.payload = payload;
          throw error;
        }
        return payload;
      });
    });
  }

  function asList(payload) {
    if (Array.isArray(payload)) {
      return payload;
    }
    if (payload && Array.isArray(payload.items)) {
      return payload.items;
    }
    return [];
  }

  global.FFN = global.FFN || {};
  global.FFN.api = api;
  global.FFN.asList = asList;
})(window);
