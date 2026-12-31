var content = document.getElementById("content");
/* Prose reads the way most of its letters do, decided once, from the first page that has any,
   so showing more never turns the file round. Code, data, subtitles and playlists stay left to
   right, which their layout depends on. */
var findsDirection = ["", "txt", "log", "nfo"].indexOf(vwExt) >= 0;
// An engine below Chromium 64 can't tell scripts apart, so there the first letter decides.
if (findsDirection && vwMostlyRightToLeft("a") === null) {
  content.dir = "auto";
  findsDirection = false;
}
var more = document.getElementById("more");
var moreNote = document.getElementById("moreNote");
var moreBtn = document.getElementById("moreBtn");
var doc = null;
var shown = 0;
var firstPage = true;
/* Letters drawn so far, which a place to reopen at may lie beyond */
var drawn = 0;

/* A file is opened by its first piece, which is on the screen before the rest is read */
var VW_FIRST_BYTES = 192 * 1024;
/* Letters in one part of the page, about. A part ends with a line, unless a line is VW_PART_MOST long. */
var VW_PART = 24 * 1024;
var VW_PART_MOST = 8 * VW_PART;
/* Whether all of the file is on the page */
var whole = false;
var drawing = Promise.resolve();

/* Letters across the screen, to guess how tall a part will be before it is laid out */
function lettersAcross() {
  var pen = document.createElement("canvas").getContext("2d");
  var style = getComputedStyle(content);
  pen.font = style.fontSize + " " + style.fontFamily;
  var one = pen.measureText("0").width || 8;
  return Math.max(10, Math.floor((content.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight)) / one));
}

/* Puts [text] on the page: a short file as it is, a long one in parts the engine passes over while they are off the screen */
function put(text) {
  if (firstPut && whole && text.length <= VW_PART) {
    content.appendChild(document.createTextNode(text));
    return;
  }
  var across = lettersAcross(), line = parseFloat(getComputedStyle(content).lineHeight) || 19.5;
  var all = document.createDocumentFragment();
  for (var from = 0; from < text.length;) {
    var end = text.indexOf("\n", from + VW_PART), to = end < 0 ? text.length : end + 1;
    if (to - from > VW_PART_MOST) {
      to = from + VW_PART_MOST;
      // Never between the halves of a character outside the BMP
      if (/[\uDC00-\uDFFF]/.test(text.charAt(to))) to--;
    }
    var part = document.createElement("div"), said = text.slice(from, to), lines = 0;
    part.className = "vw-part";
    said.split("\n").forEach(function (l) { lines += Math.max(1, Math.ceil(l.length / across)); });
    if (said.charAt(said.length - 1) === "\n") lines--;
    part.style.containIntrinsicSize = "auto " + Math.max(1, lines) * line + "px";
    part.textContent = said;
    all.appendChild(part);
    from = to;
  }
  content.appendChild(all);
}
var firstPut = true;
var halfLine = "";

/* Append rather than reassign textContent: the whole document would otherwise
   be reserialised on every page. */
function showPage(bytes) {
  drawing = drawing.then(function () { return whole ? null : drawPage(bytes); });
  return drawing;
}

function drawPage(bytes) {
  moreBtn.disabled = true;
  return doc.next(bytes).then(function (page) {
    var text = page.text;

    /* A .json file is more often than not written with no spacing at all, and
       arrives as one unbroken line. Lay it out, but only when it opens, and
       only up to the size worth drawing: a file that fits VW_JSON_MAX arrived
       whole, while a later page can be small enough to parse on its own and
       would leave the reader a document half laid out and half not. Anything
       that does not parse is shown as it is. */
    if (firstPage && text.length <= VW_JSON_MAX && vwExt === "json") {
      var laid = vwFormatJson(text);
      if (laid !== null) text = laid;
    }
    firstPage = false;

    if (findsDirection) {
      // A sample tells as well as the whole page, which can run to megabytes
      var rtl = vwMostlyRightToLeft(text.slice(0, VW_DIRECTION_SAMPLE));
      if (rtl !== null) {
        content.dir = rtl ? "rtl" : "ltr";
        findsDirection = false;
      }
    }

    whole = page.done;
    // The line a page of the file ends in the middle of waits for its other half
    text = halfLine + text;
    var end = whole ? -1 : text.lastIndexOf("\n") + 1;
    halfLine = end > 0 && text.length - end < VW_PART ? text.slice(end) : "";
    text = text.slice(0, text.length - halfLine.length);

    put(text);
    firstPut = false;
    drawn += text.length;
    shown += page.bytes;
    if (whole || bytes) {
      more.hidden = true;
    } else {
      moreNote.textContent = "Показано начало файла: " + vwFormatSize(shown) + ".";
      more.hidden = false;
      moreBtn.disabled = false;
    }
  });
}

moreBtn.addEventListener("click", function () {
  showPage().catch(function (e) { vwError("Не получилось прочитать остаток файла", String(e), true); });
});

/* Draws more of the file until [past] letters of it are on the page, or all of it is */
function drawTo(past) {
  if (drawn >= past || whole) return Promise.resolve();
  return showPage().then(function () { return drawTo(past); });
}

/* A search is over the file, not over the part that was shown so far; a huge log stops here */
var VW_FIND_MOST = 32 * 1024 * 1024;
var reading = false;
window.vwFindParts = {
  count: function () { return 1; },
  root: function () { return content; },
  show: function () { return content; },
  shown: function () { return 0; },
  busy: function () { return reading; }
};
window.vwFindWanted = function () {
  if (reading || whole || !doc || drawn >= VW_FIND_MOST) return;
  reading = true;
  drawTo(VW_FIND_MOST).catch(function (e) { console.error(e); }).then(function () {
    reading = false;
    vwFind.reread();
  });
};

vwOpenText()
  .then(function (d) {
    doc = d;
    // Unspaced JSON is laid out whole or not at all
    return showPage(vwExt === "json" ? 0 : VW_FIRST_BYTES);
  })
  .then(function () {
    vwStatusDone();
    // The rest of what opens without asking
    if (!whole && more.hidden) vwAfterPaint(function () { showPage().catch(function (e) { console.error(e); }); });
    vwSpot.keep(function () { return content; }, {
      reach: drawTo,
      whole: function () { return whole; }
    });
  })
  .catch(function (e) { vwOpenFailed("Could not read this file", String(e)); });
