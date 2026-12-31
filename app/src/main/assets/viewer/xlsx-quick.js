"use strict";

/*
 * Folio: SheetJS unpacks every part of a workbook in script, and looks through all of a sheet even when it is asked for
 * its first rows, which kept a sheet of 25 MB off the screen for seconds. Here the engine unpacks the parts by itself,
 * beside the page, and the package is put together again with nothing left to unpack. With [rows], each sheet has only
 * its first rows in it, and what follows them.
 *
 * Resolves to { bytes: the package, whole: { path: the sheet as it was } }, or to null for a package that is out of the
 * ordinary, or in an engine that cannot do it: it is then read as before.
 */
function vwQuickPackage(bytes, rows) {
  if (typeof DecompressionStream === "undefined") return Promise.resolve(null);
  var parts;
  try {
    new DecompressionStream("deflate-raw");
    parts = vwZipParts(bytes);
  } catch (e) {
    return Promise.resolve(null);
  }
  if (!parts) return Promise.resolve(null);
  var whole = {};
  return Promise.all(parts.map(function (part) {
    if (part.method === 0) return part.packed;
    return new Response(new Blob([part.packed]).stream().pipeThrough(new DecompressionStream("deflate-raw")))
      .arrayBuffer().then(function (b) { return new Uint8Array(b); });
  })).then(function (all) {
    all.forEach(function (data, i) {
      if (data.length !== parts[i].size) throw new Error("a part of another size");
      if (!rows || !/^xl\/worksheets\/[^\/]+\.xml$/i.test(parts[i].name)) return;
      var start = vwFirstOfSheet(data, rows);
      if (!start) return;
      whole[parts[i].name.toLowerCase()] = data;
      all[i] = start;
      parts[i].crc = vwCrc(start);
    });
    return { bytes: vwStoredZip(parts, all), whole: whole };
  }).catch(function () { return null; });
}

/* The parts of the package by its central directory, or null when there is anything unusual in it */
function vwZipParts(bytes) {
  var view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength), end = bytes.length - 22;
  while (end >= 0 && end > bytes.length - 65558 && view.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0 || view.getUint32(end, true) !== 0x06054b50) return null;
  var count = view.getUint16(end + 10, true), at = view.getUint32(end + 16, true), parts = [], total = 0;
  if (count === 0xFFFF || at === 0xFFFFFFFF) return null;
  for (var i = 0; i < count; i++) {
    if (view.getUint32(at, true) !== 0x02014b50) return null;
    var method = view.getUint16(at + 10, true), packed = view.getUint32(at + 20, true), size = view.getUint32(at + 24, true);
    var nameLength = view.getUint16(at + 28, true), local = view.getUint32(at + 42, true);
    // A password, a way of packing the engine has not, sizes kept elsewhere
    if ((view.getUint16(at + 8, true) & 1) || (method !== 0 && method !== 8)) return null;
    if (packed === 0xFFFFFFFF || size === 0xFFFFFFFF || local === 0xFFFFFFFF) return null;
    if (view.getUint32(local, true) !== 0x04034b50) return null;
    // More than a phone has room for is left to those who find out as they go
    if ((total += size) > 300 * 1024 * 1024) return null;
    var from = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
    if (from + packed > bytes.length) return null;
    var name = bytes.subarray(at + 46, at + 46 + nameLength);
    parts.push({
      rawName: name, name: String.fromCharCode.apply(null, name), method: method, size: size,
      flags: view.getUint16(at + 8, true) & 0x800, crc: view.getUint32(at + 16, true), packed: bytes.subarray(from, from + packed)
    });
    at += 46 + nameLength + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
  }
  return parts;
}

/* A sheet's XML with its first [rows] rows and a few more, by which a reader sees that it goes on; null for a short one */
function vwFirstOfSheet(xml, rows) {
  function is(at, text) {
    for (var i = 0; i < text.length; i++) if (xml[at + i] !== text.charCodeAt(i)) return false;
    return true;
  }
  var at = xml.indexOf(60);
  while (at >= 0 && !is(at, "<sheetData")) at = xml.indexOf(60, at + 1);
  for (var seen = 0; at >= 0 && seen < rows + 3;) {
    at = xml.indexOf(60, at + 1);
    if (at >= 0 && is(at, "<row ")) seen++;
  }
  if (at < 0) return null;
  var end = xml.lastIndexOf(60);
  while (end > at && !is(end, "</sheetData>")) end = xml.lastIndexOf(60, end - 1);
  if (end <= at) return null;
  var start = new Uint8Array(at + xml.length - end);
  start.set(xml.subarray(0, at));
  start.set(xml.subarray(end), at);
  return start;
}

var vwCrcTable = null;
function vwCrc(data) {
  if (!vwCrcTable) {
    vwCrcTable = new Int32Array(256);
    for (var n = 0; n < 256; n++) {
      for (var c = n, k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xEDB88320 : c >>> 1;
      vwCrcTable[n] = c;
    }
  }
  var crc = -1;
  for (var i = 0; i < data.length; i++) crc = (crc >>> 8) ^ vwCrcTable[(crc ^ data[i]) & 255];
  return (crc ^ -1) >>> 0;
}

/* A package of [parts] with the contents [all], none of them packed */
function vwStoredZip(parts, all) {
  var size = 22;
  parts.forEach(function (p, i) { size += 76 + 2 * p.rawName.length + all[i].length; });
  var out = new Uint8Array(size), view = new DataView(out.buffer), at = 0, locals = [];
  function about(p, i) {
    view.setUint16(at, 20, true);
    view.setUint16(at + 2, p.flags, true);
    view.setUint32(at + 10, p.crc, true);
    view.setUint32(at + 14, all[i].length, true);
    view.setUint32(at + 18, all[i].length, true);
    view.setUint16(at + 22, p.rawName.length, true);
  }
  parts.forEach(function (p, i) {
    locals.push(at);
    view.setUint32(at, 0x04034b50, true);
    at += 4;
    about(p, i);
    at += 26;
    out.set(p.rawName, at);
    out.set(all[i], at + p.rawName.length);
    at += p.rawName.length + all[i].length;
  });
  var directory = at;
  parts.forEach(function (p, i) {
    view.setUint32(at, 0x02014b50, true);
    view.setUint16(at + 4, 20, true);
    at += 6;
    about(p, i);
    view.setUint32(at + 36, locals[i], true);
    at += 40;
    out.set(p.rawName, at);
    at += p.rawName.length;
  });
  view.setUint32(at, 0x06054b50, true);
  view.setUint16(at + 8, parts.length, true);
  view.setUint16(at + 10, parts.length, true);
  view.setUint32(at + 12, at - directory, true);
  view.setUint32(at + 16, directory, true);
  return out;
}
