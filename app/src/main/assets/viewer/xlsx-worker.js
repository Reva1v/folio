"use strict";

/* Folio: reads a big workbook beside the page, which shows its first rows meanwhile. See readWorkbook in xlsx.js. */
importScripts("lib/xlsx.full.min.js");

/* Rows in one message, so that taking them over never holds the page up for long */
var ROWS_AT_ONCE = 2000;

onmessage = function (e) {
  var wb = XLSX.read(e.data.source, e.data.options);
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
};
