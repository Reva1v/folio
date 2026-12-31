"use strict";

/* Folio: reads a big workbook beside the page, which shows its first rows meanwhile. See readWorkbook in xlsx.js. */
importScripts("lib/xlsx.full.min.js", "xlsx-quick.js");

/* Rows in one message, so that taking them over never holds the page up for long */
var ROWS_AT_ONCE = 2000;

onmessage = function (e) {
  var source = e.data.source, options = e.data.options;
  if (typeof source === "string") return read(source, options);
  vwQuickPackage(source, 0).then(function (quick) {
    try {
      read(quick ? quick.bytes : source, options);
    } catch (error) {
      // Out of the promise, for the page's onerror
      setTimeout(function () { throw error; }, 0);
    }
  });
};

function read(source, options) {
  var wb = XLSX.read(source, options);
  wb.SheetNames.forEach(function (name) {
    var ws = wb.Sheets[name], data = ws["!data"] || [];
    var about = Object.assign({}, ws);
    delete about["!data"];
    postMessage({ sheet: name, about: about });
    for (var r = 0; r < data.length; r += ROWS_AT_ONCE) {
      postMessage({ of: name, from: r, rows: data.slice(r, r + ROWS_AT_ONCE) });
    }
    ws["!data"] = null;
  });
  postMessage({ all: true });
}
