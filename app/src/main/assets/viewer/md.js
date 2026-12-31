/* Nothing is read below marked's floor. The card is already up, and the library in the
   head either did not parse, below Chromium 84, or would fail on its first document,
   below 93: issue #31, where this said "marked is not defined" instead. See
   vwWebViewTooOld in app.js. */
if (!vwWebViewTooOld("Markdown files")) {
  vwFetchDoc("text")
    .then(function (txt) {
      marked.use(vwMath.extension);
      DOMPurify.addHook("uponSanitizeAttribute", notAHook);
      var start = beginningOf(txt);
      if (!start) return draw(txt).then(vwStatusDone);
      // The first screens of a long file are up while the rest is read
      return draw(start).then(function () {
        vwStatusDone();
        return new Promise(vwAfterPaint);
      }).then(function () {
        document.getElementById("content").classList.add("vw-long");
        return draw(txt);
      });
    })
    .then(function () { vwSpot.keep(function () { return document.getElementById("content"); }); })
    .catch(function (e) { vwOpenFailed("Не получилось показать файл Markdown", String(e)); });
}

/* Letters a long file is opened by, and how long it has to be */
var VW_START = 24 * 1024;
var VW_LONG = 4 * VW_START;

/* The beginning of a long file, up to a blank line outside a block of code; null for a short one */
function beginningOf(txt) {
  if (txt.length < VW_LONG) return null;
  var lines = txt.slice(0, VW_LONG).split("\n"), fence = "", length = 0;
  for (var i = 0; i < lines.length; i++) {
    var mark = /^ {0,3}(`{3,}|~{3,})/.exec(lines[i]);
    if (mark && !fence) fence = mark[1].charAt(0);
    else if (mark && mark[1].charAt(0) === fence) fence = "";
    if (length > VW_START && !fence && !lines[i].trim()) return txt.slice(0, length);
    length += lines[i].length + 1;
  }
  return null;
}

/* Resolves once [txt] is on the page, in place of what was there */
function draw(txt) {
  var content = document.getElementById("content");
  content.innerHTML = DOMPurify.sanitize(marked.parse(txt, { gfm: true, breaks: false }), PURIFY);
  pointPicturesBeside(content);
  markToDos(content);
  // Code reads left to right in a document of any language, unless the code
  // itself says otherwise.
  content.querySelectorAll("pre, code").forEach(function (el) {
    if (!el.hasAttribute("dir") && !el.parentElement.closest("pre[dir], code[dir]")) el.dir = "ltr";
  });
  return vwMath.draw(content).then(function () {
    content.dir = vwMostlyRightToLeft(proseText(content)) ? "rtl" : "ltr";
  });
}

/* The file's HTML shares the page with Gander's card and title bar, so it may not bring a
   stylesheet. Nor may it name an element as one of Gander's own hooks, such as vwFindParts:
   the browser answers that name with the element wherever the page has set none. Other ids
   stay, since a link to a place in the file goes by them. */
var PURIFY = { FORBID_TAGS: ["style"] };
function notAHook(node, data) {
  if ((data.attrName === "id" || data.attrName === "name") && /^vw/i.test(data.attrValue)) data.keepAttr = false;
}

/* GitHub shows one of a light and a dark logo, by these endings; md.html hides the other. The
   pictures are then pointed beside the file, which app.js does for the HTML page too. */
function pointPicturesBeside(root) {
  root.querySelectorAll("img[src]").forEach(function (img) {
    var only = /#gh-(dark|light)-mode-only$/.exec(img.getAttribute("src"));
    if (only) img.setAttribute("data-vw-only", only[1]);
  });
  vwPointPicturesBeside(root);
}

/* A to-do item, which md.html draws with its checkbox in place of the bullet, as GitHub does (#89).
   marked puts the box first in the item, or first in its first paragraph when the list is loose. */
function markToDos(root) {
  root.querySelectorAll("li > input[type=checkbox]:first-child, li > p:first-child > input[type=checkbox]:first-child")
    .forEach(function (box) {
      if (!box.previousSibling) box.closest("li").classList.add("vw-todo");
    });
}

/* The text that decides the document's direction, up to VW_DIRECTION_SAMPLE characters of it.
   Code is left out, since it is mostly Latin whatever language surrounds it, and so is anything
   the author gave its own dir, as that part keeps its direction anyway. */
function proseText(root) {
  var walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), node, parts = [], length = 0;
  while (length < VW_DIRECTION_SAMPLE && (node = walk.nextNode())) {
    if (!node.parentElement.closest("[dir]")) {
      parts.push(node.data);
      length += node.data.length;
    }
  }
  return parts.join("").slice(0, VW_DIRECTION_SAMPLE);
}
