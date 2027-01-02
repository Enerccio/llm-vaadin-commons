package com.github.enerccio.llm.commons.ui;

import com.github.enerccio.llm.commons.utils.BuildInfo;

import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * All the JavaScript the application runs in the browser from the server side. Every method wraps one script, the
 * element it works on is always passed as {@code $0}.
 */
public final class JavascriptLibrary {

    private JavascriptLibrary() {
    }

    // --- leaving the page ---

    /**
     * Has the browser ask its own <i>Leave site?</i> before the page is closed, reloaded or left by a typed address, while {@code warn}
     * is true (a generation runs: leaving stops it); false takes the question away again. The page cannot ask a question of its own
     * then, browsers allow only theirs.
     *
     * @param element any element of the page, the question is kept on the window
     */
    public static void warnOnLeave(Element element, boolean warn) {
        element.executeJs(
                "if ($1) {"
                        + " if (!window.__llmcLeave) { window.__llmcLeave = e => { e.preventDefault(); e.returnValue = ''; };"
                        + " window.addEventListener('beforeunload', window.__llmcLeave); }"
                        + "} else if (window.__llmcLeave) {"
                        + " window.removeEventListener('beforeunload', window.__llmcLeave); window.__llmcLeave = null; }",
                element, warn);
    }

    // --- the push connection ---

    /**
     * Has the page check that its push connection is alive, see {@link PushCheck}: it fires the events <i>llmc-push-ask</i> (with a number,
     * answered by {@link #pushArrived}), and, when no answer came, <i>llmc-push-lost</i> and then <i>llmc-push-again</i> on the element.
     *
     * @param body the element of the page
     */
    public static void watchPush(Element body) {
        body.executeJs("""
                if ($0.__llmcPush) return;
                const ANSWER = 10000, PAUSE = 30000, EVERY = 60000;
                const state = $0.__llmcPush = { number: 0, arrived: 0, proof: Date.now(), busy: false };
                const fire = name => $0.dispatchEvent(new CustomEvent(name, { detail: state.number }));
                const check = () => {
                  if (state.busy || document.hidden || !navigator.onLine) return;
                  state.busy = true;
                  state.number++;
                  fire('llmc-push-ask');
                  setTimeout(() => {
                    if (state.arrived >= state.number || document.hidden || !navigator.onLine) { state.busy = false; return; }
                    console.warn('No answer over the push connection, it is opened again');
                    fire('llmc-push-lost');
                    setTimeout(() => {
                      fire('llmc-push-again');
                      // time for the new connection and what was missed, before it is asked again
                      setTimeout(() => { state.busy = false; }, ANSWER);
                    }, 500);
                  }, ANSWER);
                };
                const used = () => { if (Date.now() - state.proof > PAUSE) check(); };
                document.addEventListener('visibilitychange', used);
                window.addEventListener('online', check);
                ['pointerdown', 'keydown'].forEach(name => window.addEventListener(name, used, { capture: true, passive: true }));
                setInterval(check, EVERY);
                """, body);
    }

    /** The answer to the question with this number, sent over the push connection. */
    public static void pushArrived(Element body, int number) {
        body.executeJs("const s = $0.__llmcPush; if (s) { s.arrived = Math.max(s.arrived, $1); s.proof = Date.now(); }", body, number);
    }

    // --- the browser's history ---

    /**
     * Moves the browser in its history once it stands on the address it moves from: a move or a new step the page is still making
     * (the router finishes one only after the server's answer) ends first. After two seconds it moves anyway.
     *
     * @param element any element of the page
     * @param from    the query of the address the steps are counted from, without the question mark
     */
    public static void goInHistory(Element element, int steps, String from) {
        element.executeJs("""
                const steps = $1;
                const sorted = query => { const all = new URLSearchParams(query); all.sort(); return all.toString(); };
                const from = sorted($2), started = Date.now();
                const go = () => {
                  if (sorted(window.location.search) !== from && Date.now() - started < 2000) {
                    setTimeout(go, 20);
                  } else {
                    // the router hears of its own move first
                    setTimeout(() => window.history.go(steps), 30);
                  }
                };
                go();
                """, element, steps, from);
    }

    /**
     * Runs {@code then} once the browser stands on the address and stays there: the router undoes a move back or forward, asks
     * the server and makes it again after the answer. After two seconds it runs anyway.
     *
     * @param element any element of the page
     * @param at      the query of the address, without the question mark
     */
    public static void whenInHistory(Element element, String at, Runnable then) {
        element.executeJs("""
                const sorted = query => { const all = new URLSearchParams(query); all.sort(); return all.toString(); };
                const at = sorted($1), started = Date.now();
                return new Promise(done => {
                  let since = 0;
                  const look = () => {
                    const now = Date.now();
                    if (sorted(window.location.search) !== at) since = 0;
                    else if (!since) since = now;
                    if (since && now - since >= 80 || now - started >= 2000) done(true);
                    else setTimeout(look, 20);
                  };
                  // the answer this came with is handled first
                  setTimeout(look, 20);
                });
                """, element, at).then(_ -> then.run(), _ -> then.run());
    }

    /**
     * Tells the element, with the event {@code llmc-dialogs}, that the number of open dialogs of the page changed: now, and on every
     * change. Calling it again replaces the earlier watch.
     */
    public static void watchDialogs(Element element) {
        element.executeJs("""
                const el = $0;
                if (el.__dialogWatch) el.__dialogWatch.disconnect();
                let open = -1;
                const count = () => {
                  const now = document.querySelectorAll('vaadin-dialog[opened]').length;
                  if (now === open) return;
                  open = now;
                  el.dispatchEvent(new CustomEvent('llmc-dialogs'));
                };
                el.__dialogWatch = new MutationObserver(changes => {
                  if (changes.some(c => c.type === 'childList' || c.target.localName === 'vaadin-dialog')) count();
                });
                el.__dialogWatch.observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: ['opened'] });
                count();
                """, element);
    }

    // --- clicks ---

    /**
     * Keeps a click on the element (a button inside a tab or a row) from reaching its parents: the element's own click
     * listeners still hear it, the tab it is in is not selected by it. Once per element; it lasts while the element is in
     * the page.
     */
    public static void keepClickInside(Element element) {
        element.executeJs("if (!$0.__llmcKeepClick) { $0.__llmcKeepClick = true;"
                + " $0.addEventListener('click', e => e.stopPropagation()); }", element);
    }

    // --- a panel that is moved ---

    /**
     * Lets the user move a fixed panel by its handle (the panel of the runs) and keeps where it was left in the browser
     * ({@code localStorage}, under the key). The panel is held by its nearer edge: in the lower half of the window by its bottom, so
     * that it grows upwards there (as in its corner) when it is expanded, else by its top. It stays inside the window, also when it
     * grows or the window is made smaller, and goes back to its place when it shrinks again. A drag is not a click on the handle's
     * parent. While it is dragged the panel carries the attribute {@code data-dragging} ({@link #keepClearOf} waits for the drop).
     *
     * @param panel  the element with {@code position: fixed}
     * @param handle the element it is dragged by
     */
    public static void makeDraggable(Element panel, Element handle, String storageKey) {
        panel.executeJs("""
                const panel = $0, handle = $1, key = $2;
                if (panel.__draggable) return;
                panel.__draggable = true;
                // where the user left it: { left, top } or { left, bottom }
                let saved = null;
                const apply = () => {
                  if (!saved) return;
                  const w = panel.offsetWidth, h = panel.offsetHeight;
                  panel.style.left = Math.max(0, Math.min(saved.left, window.innerWidth - w)) + 'px';
                  if (typeof saved.bottom === 'number') {
                    panel.style.bottom = Math.max(0, Math.min(saved.bottom, window.innerHeight - h)) + 'px';
                    panel.style.top = 'auto';
                  } else {
                    panel.style.top = Math.max(0, Math.min(saved.top, window.innerHeight - h)) + 'px';
                    panel.style.bottom = 'auto';
                  }
                };
                const placeAt = (left, top) => {
                  const h = panel.offsetHeight;
                  saved = top + h / 2 > window.innerHeight / 2 ? { left, bottom: window.innerHeight - top - h } : { left, top };
                  apply();
                };
                try { saved = JSON.parse(localStorage.getItem(key) || 'null'); } catch (e) { saved = null; }
                if (!saved || typeof saved.left !== 'number') saved = null;
                if (saved) requestAnimationFrame(apply);
                window.addEventListener('resize', apply);
                // expanded or folded: inside the window again, or back to where it was left
                new ResizeObserver(apply).observe(panel);
                let start = null, moved = false;
                handle.addEventListener('pointerdown', e => {
                  const box = panel.getBoundingClientRect();
                  start = { x: e.clientX, y: e.clientY, left: box.left, top: box.top };
                  moved = false;
                  try { handle.setPointerCapture(e.pointerId); } catch (err) {}
                  e.preventDefault();
                });
                handle.addEventListener('pointermove', e => {
                  if (!start) return;
                  const dx = e.clientX - start.x, dy = e.clientY - start.y;
                  if (!moved && Math.abs(dx) + Math.abs(dy) < 4) return;
                  if (!moved) panel.setAttribute('data-dragging', '');
                  moved = true;
                  placeAt(start.left + dx, start.top + dy);
                });
                const end = () => {
                  if (!start) return;
                  start = null;
                  panel.removeAttribute('data-dragging');
                  if (moved) {
                    try { localStorage.setItem(key, JSON.stringify(saved)); } catch (e) {}
                  }
                };
                handle.addEventListener('pointerup', end);
                handle.addEventListener('pointercancel', end);
                handle.addEventListener('click', e => { if (moved) { e.stopPropagation(); moved = false; } }, true);
                """, panel, handle, storageKey);
    }

    // --- a drawer at the side of the window ---

    /** The custom property of the page ({@code <html>}) that holds the width of the side drawer, see {@link #resizableSideDrawer}. */
    public static final String SIDE_DRAWER_WIDTH = "--side-drawer-width";

    /**
     * Lets the user change the width of a drawer at the right side of the window by dragging its handle, and keeps the width
     * in the browser ({@code localStorage}, under the key, as a fraction of the window). The width is the custom property
     * {@link #SIDE_DRAWER_WIDTH} of the page, so the stylesheet can make room for the drawer elsewhere too (the page, the
     * dialogs); without a saved width the stylesheet's default applies. It stays between 15% and 70% of the window. Not on a
     * phone's width, where the drawer comes from the bottom.
     *
     * @param panel  the drawer
     * @param handle the element at its left edge it is dragged by
     */
    public static void resizableSideDrawer(Element panel, Element handle, String storageKey) {
        panel.executeJs("""
                const panel = $0, handle = $1, key = $2, property = $3;
                if (panel.__sideDrawer) return;
                panel.__sideDrawer = true;
                const root = document.documentElement;
                const clamp = f => Math.max(0.15, Math.min(0.7, f));
                const apply = f => root.style.setProperty(property, (clamp(f) * 100).toFixed(2) + 'vw');
                let saved = NaN;
                try { saved = parseFloat(localStorage.getItem(key)); } catch (e) {}
                if (!isNaN(saved)) apply(saved);
                let dragging = false, fraction = NaN;
                handle.addEventListener('pointerdown', e => {
                  if (window.innerWidth < 768) return;
                  dragging = true;
                  panel.setAttribute('data-dragging', '');
                  try { handle.setPointerCapture(e.pointerId); } catch (err) {}
                  e.preventDefault();
                });
                handle.addEventListener('pointermove', e => {
                  if (!dragging) return;
                  fraction = clamp((window.innerWidth - e.clientX) / window.innerWidth);
                  apply(fraction);
                });
                const end = () => {
                  if (!dragging) return;
                  dragging = false;
                  panel.removeAttribute('data-dragging');
                  if (!isNaN(fraction)) {
                    try { localStorage.setItem(key, String(fraction)); } catch (e) {}
                  }
                };
                handle.addEventListener('pointerup', end);
                handle.addEventListener('pointercancel', end);
                """, panel, handle, storageKey, SIDE_DRAWER_WIDTH);
    }

    /**
     * Sets or removes a class of the page's root element ({@code <html>}), for a stylesheet rule that changes the whole page
     * (a drawer the page makes room for).
     */
    public static void setRootClass(Page page, String className, boolean on) {
        page.executeJs("document.documentElement.classList.toggle($0, $1)", className, on);
    }

    /**
     * Makes the dialogs (those open and those that open later, also one opened from another dialog, which is put inside it)
     * end where the side drawer begins ({@link #SIDE_DRAWER_WIDTH}), or puts them back. A dialog's overlay is inside its shadow root, so a page rule can't move it: while {@code on} a
     * small stylesheet is added to the shadow root of every {@code vaadin-dialog}. Not on a phone's width.
     */
    public static void makeRoomInDialogs(Page page, boolean on) {
        page.executeJs("""
                const on = $0, property = $1;
                let room = window.__sideDrawerRoom;
                if (!room) {
                  const sheet = new CSSStyleSheet();
                  sheet.replaceSync('@media (min-width: 768px) { #overlay { inset-inline-end: calc(var(' + property
                      + ', 20vw) + var(--vaadin-overlay-viewport-inset, 16px)) !important; } }');
                  const add = d => {
                    if (d.shadowRoot && !d.shadowRoot.adoptedStyleSheets.includes(sheet)) {
                      d.shadowRoot.adoptedStyleSheets = [...d.shadowRoot.adoptedStyleSheets, sheet];
                    }
                  };
                  const remove = d => {
                    if (d.shadowRoot) d.shadowRoot.adoptedStyleSheets = d.shadowRoot.adoptedStyleSheets.filter(x => x !== sheet);
                  };
                  // a dialog opened from a modal dialog is put inside that dialog, and a dialog may come with what holds it
                  const observer = new MutationObserver(records => records.forEach(r => r.addedNodes.forEach(n => {
                    if (n.nodeType !== 1) return;
                    const dialogs = [...n.querySelectorAll('vaadin-dialog')];
                    if (n.localName === 'vaadin-dialog') dialogs.unshift(n);
                    if (dialogs.length) requestAnimationFrame(() => dialogs.forEach(add));
                  })));
                  room = window.__sideDrawerRoom = { sheet, add, remove, observer };
                }
                if (on) {
                  document.querySelectorAll('vaadin-dialog').forEach(room.add);
                  room.observer.observe(document.body, { childList: true, subtree: true });
                } else {
                  room.observer.disconnect();
                  document.querySelectorAll('vaadin-dialog').forEach(room.remove);
                }
                """, on, SIDE_DRAWER_WIDTH);
    }

    /**
     * The event data expression of a click listener on rendered text: when the click is on a link whose address starts with
     * {@code hrefPrefix}, the browser's own move to the address is stopped and the address is the data; for any other click
     * the data is empty. The path of the event is used because the rendered text may be in a shadow root.
     * <pre>{@code markdown.getElement().addEventListener("click", e -> follow(e.getEventData().get(expression)))
     *         .addEventData(expression);}</pre>
     * The prefix may be any text: it is compared as text and never runs as a script. Letters, digits and the characters of
     * an address ({@code - . _ ~ : / ? # [ ] @ ! $ & ( ) * + , ; = %}) stand in the expression as they are, every other
     * character (a quote, a backslash, a line break, a space) as the Unicode escape of a JavaScript string.
     *
     * @param hrefPrefix how the address of the links starts ({@code "#"}, {@code "/manual/"}); not {@code null}
     */
    public static String linkClickEventData(String hrefPrefix) {
        Objects.requireNonNull(hrefPrefix, "hrefPrefix");
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < hrefPrefix.length(); i++) {
            char c = hrefPrefix.charAt(i);
            if (c < 128 && (Character.isLetterOrDigit(c) || "-._~:/?#[]@!$&()*+,;=%".indexOf(c) >= 0)) {
                prefix.append(c);
            } else {
                prefix.append(String.format("\\u%04x", (int) c));
            }
        }
        return "(function () {"
                + " var a = event.composedPath().find(function (e) { return e.tagName === 'A'; });"
                + " var href = a && a.getAttribute('href');"
                + " if (href && href.indexOf('" + prefix + "') === 0) { event.preventDefault(); return href; }"
                + " return ''; })()";
    }

    // --- clipboard ---

    /**
     * Sets the language of the page ({@code <html lang>}), which screen readers, the spell check of text fields and CSS
     * hyphenation go by.
     *
     * @param code the code of the language ({@code en}, {@code ja}, ...)
     */
    public static void setDocumentLanguage(Page page, String code) {
        page.executeJs("document.documentElement.lang = $0;", code);
    }

    /**
     * Copies the text to the clipboard of the browser. The Clipboard API exists only on a secure page (https or
     * localhost) and may be refused; then the text is copied from a hidden text area with {@code execCommand('copy')},
     * as on a server reached by http on the local network.
     */
    public static void copyToClipboard(Page page, String text) {
        copyToClipboard(page, text, null);
    }

    /**
     * Copies the text to the clipboard as {@link #copyToClipboard(Page, String)} and tells whether it was copied
     * ({@code false}: the browser refused both ways, the user has to select and copy it).
     *
     * @param done called with the outcome, {@code null} for none
     */
    public static void copyToClipboard(Page page, String text, java.util.function.Consumer<Boolean> done) {
        var result = page.executeJs("""
                var text = $0;
                function fallback() {
                  var area = document.createElement('textarea');
                  area.value = text;
                  area.setAttribute('readonly', '');
                  area.style.position = 'fixed';
                  area.style.top = '0';
                  area.style.left = '0';
                  area.style.opacity = '0';
                  document.body.appendChild(area);
                  area.focus();
                  area.select();
                  var copied = false;
                  try { copied = document.execCommand('copy'); } catch (e) { copied = false; }
                  document.body.removeChild(area);
                  return copied;
                }
                if (navigator.clipboard && window.isSecureContext) {
                  return navigator.clipboard.writeText(text).then(function () { return true; }, fallback);
                }
                return fallback();
                """, text);
        if (done != null) {
            result.then(Boolean.class, done::accept, error -> done.accept(false));
        }
    }

    /**
     * Copies the picture of an {@code img} element to the clipboard as a PNG (browsers take no other image type, so
     * any other format is drawn into a canvas first), so it can be pasted into another program. Browsers allow it only
     * on a secure page (HTTPS or localhost), in a click of the user; there is no other way to put a picture into the
     * clipboard, so elsewhere it is not copied.
     *
     * @param image the {@code img} element
     * @param done  called with whether the picture was copied, {@code null} for none
     */
    public static void copyImageToClipboard(Element image, java.util.function.Consumer<Boolean> done) {
        var result = image.executeJs("""
                var img = $0;
                if (!(navigator.clipboard && window.ClipboardItem && window.isSecureContext)) {
                  return false;
                }
                var png = fetch(img.currentSrc || img.src, { credentials: 'same-origin' })
                  .then(function (response) { return response.blob(); })
                  .then(function (blob) {
                    if (blob.type === 'image/png') { return blob; }
                    return createImageBitmap(blob).then(function (bitmap) {
                      var canvas = document.createElement('canvas');
                      canvas.width = bitmap.width;
                      canvas.height = bitmap.height;
                      canvas.getContext('2d').drawImage(bitmap, 0, 0);
                      return new Promise(function (resolve, reject) {
                        canvas.toBlob(function (b) { b ? resolve(b) : reject(new Error('no PNG')); }, 'image/png');
                      });
                    });
                  });
                // the item gets the promise at once: Safari copies only in the click itself
                return navigator.clipboard.write([new ClipboardItem({ 'image/png': png })])
                  .then(function () { return true; }, function () { return false; });
                """);
        if (done != null) {
            result.then(Boolean.class, done::accept, error -> done.accept(false));
        }
    }

    /**
     * Sends the images pasted into the element (Ctrl+V of a picture from the clipboard) to the upload, as if they were
     * picked in it. A paste of text is left alone.
     *
     * @param element the box the user pastes into
     * @param upload  the {@code vaadin-upload} the images go to
     */
    public static void forwardPastedImages(Element element, Element upload) {
        forwardPastedImages(element, upload, false);
    }

    /**
     * Like {@link #forwardPastedImages(Element, Element)}; with {@code replace} the files already in the upload's list
     * are dropped first, so an upload of one file ({@code maxFiles} 1) takes the pasted picture in place of the
     * earlier one instead of refusing it.
     *
     * @param element the box the user pastes into
     * @param upload  the {@code vaadin-upload} the images go to
     * @param replace whether the pasted images replace the files in the upload's list
     */
    public static void forwardPastedImages(Element element, Element upload, boolean replace) {
        element.executeJs(
                "$0.addEventListener('paste', e => {"
                        + " const files = Array.from(e.clipboardData ? e.clipboardData.files : []).filter(f => f.type.startsWith('image/'));"
                        + " if (files.length) { e.preventDefault(); if ($2) { $1.files = []; } $1.uploadFiles($2 ? files.slice(0, 1) : files); } });",
                element,
                upload,
                replace
        );
    }

    // --- tree ---

    /**
     * Renders the Treant tree described by the JSON configuration into the element.
     */
    public static void renderTreant(Element element, String jsonConfig) {
        element.executeJs(
                "if (window.renderTreant) { window.renderTreant($0, JSON.parse($1)); }",
                element,
                jsonConfig
        );
    }

    // --- graph ---

    /**
     * Draws the graph described by the JSON configuration into the element.
     */
    public static void renderGraph(Element element, String jsonConfig) {
        element.executeJs(
                "if (window.renderGraph) { window.renderGraph($0, JSON.parse($1)); }",
                element,
                jsonConfig
        );
    }

    // --- chart ---

    /**
     * Draws the Chart.js chart described by the JSON configuration into the element.
     */
    public static void renderChart(Element element, String jsonConfig) {
        element.executeJs(
                "if (window.renderChart) { window.renderChart($0, JSON.parse($1)); }",
                element,
                jsonConfig
        );
    }

    // --- page ---

    /**
     * Creates the {@code <style>} element with the given id in the page head, or replaces the content of the existing one.
     */
    public static void setPageStyle(Page page, String id, String css) {
        page.executeJs("""
                let style = document.getElementById($0);
                if (!style) {
                  style = document.createElement('style');
                  style.id = $0;
                  document.head.appendChild(style);
                }
                style.textContent = $1;
                """, id, css);
    }

    /** Removes the style element with the id from the page. */
    public static void removePageStyle(Page page, String id) {
        page.executeJs("document.getElementById($0)?.remove();", id);
    }

    /**
     * Removes the {@code <style>} element with the given id unless an element of the page still carries the class it is for. It
     * waits for the changes of the page that come with the same response (the host of the style being removed from it).
     */
    public static void removePageStyleUnlessUsed(Page page, String id, String cssClass) {
        page.executeJs("""
                setTimeout(() => {
                  if (!document.getElementsByClassName($1).length) {
                    document.getElementById($0)?.remove();
                  }
                }, 0);
                """, id, cssClass);
    }

    /**
     * Makes the login overlay accept an empty password.
     */
    public static void disableLoginPasswordValidation(Element element) {
        element.executeJs("document.getElementById('vaadinLoginPassword').validate = document.getElementById('vaadinLoginPassword').checkValidity = function () { return true; };");
    }

    // --- element geometry ---

    /**
     * Resolves to {@code x;y;w;h} of the element, x and y relative to the document.
     */
    public static PendingJavaScriptResult getPositionAndSize(Element element) {
        return element.executeJs("" +
                "return (function () { \n" +
                "   var w = $0.clientWidth; \n" +
                "   var h = $0.clientHeight; \n" +
                "   var bb = $0.getBoundingClientRect(); \n" +
                "   var x = bb.left + window.scrollX; \n" +
                "   var y = bb.top + window.scrollY; \n" +
                "   return '' + x + ';' + y + ';' + w + ';' + h; \n" +
                "} ())", element);
    }

    // --- scrolling ---

    /** Scrolls the element to the position from its top. */
    public static void setScrollTop(Element element, int pixelsFromTop) {
        element.executeJs("$0.scrollTop = $1", element, pixelsFromTop);
    }

    /**
     * Scrolls the text area of a Vaadin {@code TextArea} (the element of the field) to its last line, after the value
     * that was just set is rendered.
     */
    public static void scrollTextAreaToBottom(Element textArea) {
        textArea.executeJs("""
                requestAnimationFrame(() => {
                  const input = $0.inputElement;
                  if (input) input.scrollTop = input.scrollHeight;
                });
                """, textArea);
    }

    /**
     * Keeps the inner textarea of a Vaadin {@code TextArea} as tall as its text. The field measures the text only when
     * the value or its own size changes, so when the scrollbar of the field appears (the text gets narrower and wraps
     * into more lines) or the font loads the textarea stays too short and the end of the text cannot be scrolled to
     * until the field is resized. Re-measures when the width of the scrolling container changes.
     */
    public static void keepTextAreaFitted(Element textArea) {
        textArea.executeJs("""
                const field = $0;
                if (field._fitObserver) return;
                const fit = () => {
                  field._fitFrame = null;
                  if (typeof field._updateHeight === 'function') field._updateHeight();
                };
                const schedule = () => {
                  if (!field._fitFrame) field._fitFrame = requestAnimationFrame(fit);
                };
                requestAnimationFrame(() => {
                  const inputField = field._inputField;
                  if (!inputField) return;
                  field._fitObserver = new ResizeObserver(schedule);
                  field._fitObserver.observe(inputField);
                  if (field.inputElement) field._fitObserver.observe(field.inputElement);
                  schedule();
                });
                """, textArea);
    }

    /** Scrolls the element to the position from its left. */
    public static void setScrollLeft(Element element, int pixelsFromLeft) {
        element.executeJs("$0.scrollLeft = $1", element, pixelsFromLeft);
    }

    /**
     * Defines {@code window.llmcOnPage(target, type, el, method, capture)}: a listener of a page wide target ({@code document},
     * {@code window}) that calls {@code el[method](event)} while the element is in the page and returns the listener (to remove
     * it). It holds the element weakly and is removed at its first event after the element is gone, or when another one is
     * added: a listener of the page that closes over an element keeps the element and everything around it (a closed window)
     * in memory for as long as the page lives. Made with {@code new Function}, in the global scope, as page wide helpers must be: a function made
     * inside a script shares the scope of every function of that script, the element too.
     */
    private static final String PAGE_LISTENER = """
            window.llmcOnPage = window.llmcOnPage || new Function('target', 'type', 'el', 'method', 'capture', String.raw`
                var ref = new WeakRef(el);
                el = null;
                // the listeners of elements that are gone, and of no event since, go now
                var all = window.__llmcPageListeners = (window.__llmcPageListeners || []).filter(function (x) {
                    if (x.ref.deref()) { return true; }
                    x.target.removeEventListener(x.type, x.listener, x.capture);
                    return false;
                });
                var listener = function (e) {
                    var node = ref.deref();
                    if (!node) { target.removeEventListener(type, listener, capture); return; }
                    if (node.isConnected && node[method]) { node[method](e); }
                };
                target.addEventListener(type, listener, capture);
                all.push({ target: target, type: type, ref: ref, listener: listener, capture: capture });
                return listener;
            `);
            """;

    /**
     * Installs (once) the listener behind the sticky bottom scroll: {@code el._stick} is cleared as soon as the user
     * scrolls up and set again when the bottom is reached. Content growth never changes {@code scrollTop}, so it cannot
     * unstick or restick by itself, unlike measuring the distance to the bottom after the content already grew.
     */
    private static final String INSTALL_STICKY_SCROLL = """
            const installSticky = (el) => {
              if (el._stickInstalled) return;
              el._stickInstalled = true;
              el._lastTop = el.scrollTop;
              el._stick = (el.scrollHeight - el.scrollTop - el.clientHeight) < 8;
              el.addEventListener('scroll', () => {
                const top = el.scrollTop;
                if (top < el._lastTop) {
                  el._stick = false;
                }
                if ((el.scrollHeight - top - el.clientHeight) < 8) {
                  el._stick = true;
                }
                el._lastTop = top;
              }, {passive: true});
            };
            """;

    /** Scrolls the element to its bottom and keeps it there while content is added, until the user scrolls up. */
    public static void scrollToBottom(Element element) {
        element.executeJs(INSTALL_STICKY_SCROLL + """
                installSticky($0);
                $0._stick = true;
                $0.scrollTop = $0.scrollHeight;
                $0._lastTop = $0.scrollTop;
                """, element);
    }

    /**
     * Scrolls to the bottom once the layout following the current changes is done, and sticks to the bottom again.
     */
    public static void scrollToBottomAfterLayout(Element element) {
        element.executeJs(INSTALL_STICKY_SCROLL + """
                installSticky($0);
                $0._stick = true;
                requestAnimationFrame(() => {
                  requestAnimationFrame(() => {
                    $0.scrollTop = $0.scrollHeight;
                    $0._lastTop = $0.scrollTop;
                  });
                });
                """, element);
    }

    /**
     * Puts the element back where the user had it after its content was replaced: at the bottom when it was stuck
     * there, otherwise at the same distance from the top, which is set again while the new content settles (its
     * Markdown is rendered after it is in the page) until the user scrolls on their own. A list that is not seen when its
     * content is replaced (another tab of the window, which hides it and loses its scroll, or another tab of the browser, which
     * does not run animation frames or resize observers) is put back when it is seen again, from where it was when the content
     * was replaced.
     *
     * @param element the scroll element
     * @param content the element whose size changes while the content settles
     */
    public static void restoreScroll(Element element, Element content) {
        element.executeJs(PAGE_LISTENER + INSTALL_STICKY_SCROLL + """
                const el = $0;
                const content = $1;
                installSticky(el);
                // a list drawn again before it was seen, or while the last drawing is still being put back (several steps
                // after a generation that change it), keeps the place of the first time: the scroll of a
                // list being put back is not where the user reads, its content may still be too short to reach it
                const pending = el._restorePos || el._restoreTarget;
                if (el._restoreStop) el._restoreStop();
                // read now: the new content is shorter, the browser moves the scroll up and tells it later
                const stick = pending ? pending.stick : el._stick;
                const top = pending ? pending.top : el._lastTop;
                // the edges load nothing until the list is back in place (see watchEdge)
                el._restoring = true;
                const settled = () => {
                  el._restoring = false;
                  requestAnimationFrame(() => ['_check-edge-top', '_check-edge-bottom'].forEach(k => el[k] && el[k]()));
                };
                const events = ['wheel', 'touchstart', 'pointerdown', 'keydown'];
                let observer = null;
                let timer = null;
                let waiting = null;
                let stopped = false;
                // stops this restore only: one replaced by a later drawing leaves the state of the new one alone
                const stop = () => {
                  if (stopped) return;
                  stopped = true;
                  if (observer) observer.disconnect();
                  if (waiting) waiting();
                  clearTimeout(timer);
                  events.forEach(name => el.removeEventListener(name, stop));
                  el._restoreStop = null;
                  el._restoreTarget = null;
                  if (el._restoring) settled();
                };
                el._restoreStop = stop;
                const restore = () => {
                  el._restoreTarget = {stick: stick, top: top};
                  if (stick) {
                    requestAnimationFrame(() => requestAnimationFrame(() => {
                      if (stopped) return;
                      el.scrollTop = el.scrollHeight;
                      el._lastTop = el.scrollTop;
                      stop();
                    }));
                    return;
                  }
                  const apply = () => {
                    if (Math.abs(el.scrollTop - top) > 1) el.scrollTop = top;
                    el._lastTop = el.scrollTop;
                  };
                  events.forEach(name => el.addEventListener(name, stop, {passive: true}));
                  observer = new ResizeObserver(apply);
                  observer.observe(content);
                  timer = setTimeout(stop, 1500);
                  apply();
                  settled();
                };
                const seen = () => !document.hidden && el.clientHeight > 0;
                if (seen()) {
                  restore();
                  return;
                }
                const check = () => {
                  if (waiting && seen()) {
                    waiting();
                    restore();
                  }
                };
                const watcher = new ResizeObserver(check);
                watcher.observe(el);
                el._restoreCheck = check;
                const visibility = window.llmcOnPage(document, 'visibilitychange', el, '_restoreCheck', false);
                el._restorePos = {stick: stick, top: top};
                waiting = () => {
                  watcher.disconnect();
                  document.removeEventListener('visibilitychange', visibility, false);
                  el._restoreCheck = null;
                  el._restorePos = null;
                  waiting = null;
                };
                """, element, content);
    }

    /**
     * Opens a list at its end: scrolls to the bottom and keeps it there while the content settles (its Markdown is rendered after it
     * is in the page, so its height is not final when the first scroll runs), until the user scrolls on their own or a
     * moment has passed. Sticks to the bottom afterwards like {@link #scrollToBottom}.
     *
     * @param element the scroll element
     * @param content the element whose size changes while the content settles
     */
    public static void scrollToBottomWhileSettling(Element element, Element content) {
        element.executeJs(INSTALL_STICKY_SCROLL + """
                const el = $0;
                const content = $1;
                installSticky(el);
                el._stick = true;
                if (el._settleStop) el._settleStop();
                const apply = () => {
                  if (!el._stick) return;
                  el.scrollTop = el.scrollHeight;
                  el._lastTop = el.scrollTop;
                };
                const observer = new ResizeObserver(apply);
                const events = ['wheel', 'touchstart', 'pointerdown', 'keydown'];
                const stop = () => {
                  observer.disconnect();
                  clearTimeout(el._settleTimer);
                  events.forEach(name => el.removeEventListener(name, stop));
                  el._settleStop = null;
                };
                el._settleStop = stop;
                events.forEach(name => el.addEventListener(name, stop, {passive: true}));
                observer.observe(content);
                el._settleTimer = setTimeout(stop, 1500);
                requestAnimationFrame(() => requestAnimationFrame(apply));
                """, element, content);
    }

    /**
     * Shows the end of a text a model writes in a small box that scrolls, and follows it while the box is at its bottom. When the user
     * scrolls up, the box keeps the text it has, also its beginning, which the end of a longer text no longer has: what they read does not
     * move. Back at the bottom it shows the newest text and follows it again. The text is set in the browser only, the element must have no
     * content of its own on the server.
     *
     * @param element the box, the element that scrolls
     * @param text    the text as it is now
     * @param restart the box was not shown before this (closed, or another text): it follows the text again
     */
    public static void showLiveText(Element element, String text, boolean restart) {
        element.executeJs(INSTALL_STICKY_SCROLL + """
                const el = $0;
                installSticky(el);
                if (!el._showLive) {
                  el._stick = true;
                  el._showLive = () => {
                    el.textContent = el._liveNext;
                    el._liveNext = null;
                    el.scrollTop = el.scrollHeight;
                    el._lastTop = el.scrollTop;
                  };
                  el.addEventListener('scroll', () => {
                    if (el._stick && el._liveNext !== null) el._showLive();
                  }, {passive: true});
                }
                if ($2 || el.clientHeight === 0) {
                  el._stick = true;
                } else if (el.scrollTop < el._lastTop - 1 && el.scrollHeight - el.scrollTop - el.clientHeight >= 8) {
                  // scrolled up a moment ago, the browser has not sent the event yet
                  el._stick = false;
                }
                el._liveNext = $1;
                if (el._stick) el._showLive();
                """, element, text, restart);
    }

    /**
     * Scrolls to the bottom while the element is stuck to it, i.e. until the user scrolls up; reaching the bottom again
     * sticks it again.
     */
    public static void scrollToBottomIfAtBottom(Element element) {
        element.executeJs(INSTALL_STICKY_SCROLL + """
                const el = $0;
                installSticky(el);
                requestAnimationFrame(() => {
                  if (el._stick) {
                    el.scrollTop = el.scrollHeight;
                    el._lastTop = el.scrollTop;
                  }
                });
                """, element);
    }

    /**
     * Where a part is in the scrolled content (not in the window), to find it again after parts were added or dropped
     * around it: {@code anchorOf} picks the first part the user sees and {@code anchorPos} is its position in the
     * content, which the user's own scrolling does not change.
     */
    private static final String ANCHOR_HELPERS = """
            const anchorPos = (el, node) =>
              node.getBoundingClientRect().top - el.getBoundingClientRect().top + el.scrollTop;
            const anchorOf = (el, content) => {
              const top = el.getBoundingClientRect().top;
              for (const node of content.children) {
                const rect = node.getBoundingClientRect();
                if (rect.height > 0 && rect.bottom > top + 1) {
                  return {node: node, pos: anchorPos(el, node)};
                }
              }
              return null;
            };
            """;

    /**
     * Fires {@code edge-top} (or {@code edge-bottom}) on the scroll element when it is scrolled close to that edge, to
     * load more content there. The event has {@code detail.far}, the distance in pixels from the opposite edge, so
     * the server drops parts there only when that is far enough not to be needed again at once. After every load the
     * server calls this again: {@code armed} is whether there is more to load, if there is not, nothing fires until it
     * is called with {@code true}. The check also runs once the layout following the current changes is done, so
     * content that does not fill the element asks for more at once. The part the user sees first is remembered when
     * the event fires, {@link #restoreAnchor} puts it back in place.
     *
     * @param element the scroll element
     * @param content the element whose children are the parts
     */
    public static void watchEdge(Element element, Element content, boolean top, boolean armed) {
        element.executeJs(PAGE_LISTENER + ANCHOR_HELPERS + """
                const el = $0;
                const content = $1;
                const top = $2;
                const name = top ? 'edge-top' : 'edge-bottom';
                const busy = '_busy-' + name;
                const check = '_check-' + name;
                if (!el[check]) {
                  el[check] = () => {
                    // a list that is not seen has no scroll (0 from both edges) and one being put back is not where the user
                    // reads yet: loading there would fill it with parts the user is not near
                    if (el[busy] || el._restoring || document.hidden || el.clientHeight === 0) return;
                    const bottomGap = el.scrollHeight - el.scrollTop - el.clientHeight;
                    const distance = top ? el.scrollTop : bottomGap;
                    if (distance < 400) {
                      el[busy] = true;
                      el._anchor = anchorOf(el, content);
                      el.dispatchEvent(new CustomEvent(name, {detail: {far: top ? bottomGap : el.scrollTop}}));
                    }
                  };
                  el.addEventListener('scroll', el[check], {passive: true});
                  // checked again when the list is seen again (the size of a hidden one is 0)
                  new ResizeObserver(() => el[check]()).observe(el);
                  window.llmcOnPage(document, 'visibilitychange', el, check, false);
                }
                el[busy] = !$3;
                requestAnimationFrame(() => requestAnimationFrame(el[check]));
                """, element, content, top, armed);
    }

    /**
     * Keeps the part the user sees in place after parts were added above it or dropped from there (the part that
     * {@link #watchEdge} remembered when it fired). The position is corrected again while the new parts settle, their
     * Markdown is rendered after they are in the page.
     *
     * @param element the scroll element
     * @param content the element whose children are the parts
     */
    public static void restoreAnchor(Element element, Element content) {
        element.executeJs(ANCHOR_HELPERS + """
                const el = $0;
                const content = $1;
                const anchor = el._anchor;
                if (!anchor || !anchor.node.isConnected) return;
                const apply = () => {
                  if (!anchor.node.isConnected) return;
                  const pos = anchorPos(el, anchor.node);
                  if (pos !== anchor.pos) {
                    el.scrollTop += pos - anchor.pos;
                    el._lastTop = el.scrollTop;
                    anchor.pos = pos;
                  }
                };
                apply();
                if (el._anchorObserver) el._anchorObserver.disconnect();
                el._anchorObserver = new ResizeObserver(apply);
                el._anchorObserver.observe(content);
                clearTimeout(el._anchorTimer);
                el._anchorTimer = setTimeout(() => el._anchorObserver.disconnect(), 1500);
                """, element, content);
    }

    /**
     * Scrolls the element to the top of its scroll parent and flashes an outline around it.
     */
    public static void scrollToAndHighlight(Element element) {
        element.executeJs("""
                requestAnimationFrame(() => {
                  requestAnimationFrame(() => {
                    $0.scrollIntoView({block: 'start'});
                    $0.animate([{outline: '3px solid var(--lumo-warning-color)'}, {outline: '3px solid transparent'}],
                               {duration: 2000});
                  });
                });
                """, element);
    }

    /**
     * Scrolls the middle of the screen to the match of a search inside the element (the {@code mark} with the CSS class),
     * to the element itself when it has none.
     */
    public static void scrollToSearchMatch(Element element, String currentCssClass) {
        element.executeJs("""
                requestAnimationFrame(() => {
                  requestAnimationFrame(() => {
                    const match = $0.querySelector('mark.' + $1);
                    (match || $0).scrollIntoView({block: 'center'});
                  });
                });
                """, element, currentCssClass);
    }

    /**
     * Scrolls the element to the top of its scroll parent once the layout following the current changes is done.
     */
    public static void scrollIntoViewAfterLayout(Element element) {
        element.executeJs("""
                requestAnimationFrame(() => {
                  requestAnimationFrame(() => $0.scrollIntoView({block: 'start'}));
                });
                """, element);
    }

    // --- reader position ---

    private static final String READER_POSITION_KEY = BuildInfo.current().setting("reader.position.");

    /**
     * Keeps the id of the item the reader sees first in the {@code localStorage} of the browser, under the uuid of
     * the document, while the user scrolls (the server never learns it, it is read back by {@link #readReaderPosition}).
     * The parts are the children of {@code content} that have the attribute {@code data-message-id}.
     *
     * @param element the scroll element
     * @param content the element whose children are the parts
     */
    public static void rememberReaderPosition(Element element, Element content, String manuscriptUuid) {
        element.executeJs(PAGE_LISTENER + """
                const el = $0;
                const content = $1;
                const key = $2 + $3;
                if (el._positionKey === key) return;
                el._positionKey = key;
                if (!el._positionInstalled) {
                  el._positionInstalled = true;
                  const save = () => {
                    const top = el.getBoundingClientRect().top;
                    for (const node of el._positionContent.children) {
                      const id = node.getAttribute('data-message-id');
                      if (id !== null && node.getBoundingClientRect().bottom > top + 1) {
                        try { localStorage.setItem(el._positionKey, id); } catch (e) {}
                        return;
                      }
                    }
                  };
                  el.addEventListener('scroll', () => {
                    clearTimeout(el._positionTimer);
                    el._positionTimer = setTimeout(save, 250);
                  }, {passive: true});
                  el._positionSave = save;
                  window.llmcOnPage(window, 'pagehide', el, '_positionSave', false);
                }
                el._positionContent = content;
                """, element, content, READER_POSITION_KEY, manuscriptUuid);
    }

    /**
     * The id of the item the reader saw first when the user left the document last time, as text; {@code null} when there
     * is none or the storage is blocked.
     */
    public static PendingJavaScriptResult readReaderPosition(Page page, String manuscriptUuid) {
        return page.executeJs("""
                try { return localStorage.getItem($0 + $1); } catch (e) { return null; }
                """, READER_POSITION_KEY, manuscriptUuid);
    }

    private static final String VIEWER_FOLDER_COOKIE = BuildInfo.current().getId() + "_viewer_folder";

    /**
     * Keeps where the list of the viewer was left (the uuid of the folder, or a marker for the favorites; empty is the top
     * level) in a cookie of the browser, for a year. The list reads it back by {@link #readViewerFolder}.
     */
    public static void rememberViewerFolder(Page page, String value) {
        page.executeJs("""
                document.cookie = $0 + '=' + encodeURIComponent($1) + '; path=/; max-age=31536000; SameSite=Lax'
                        + (location.protocol === 'https:' ? '; Secure' : '');
                """, VIEWER_FOLDER_COOKIE, value);
    }

    /**
     * What {@link #rememberViewerFolder} stored in this browser; empty text when nothing was or cookies are blocked.
     */
    public static PendingJavaScriptResult readViewerFolder(Page page) {
        return page.executeJs("""
                const prefix = $0 + '=';
                const found = document.cookie.split('; ').find(c => c.startsWith(prefix));
                if (!found) return '';
                try { return decodeURIComponent(found.substring(prefix.length)); } catch (e) { return ''; }
                """, VIEWER_FOLDER_COOKIE);
    }

    // --- element events ---

    /**
     * Fires {@code chip-click} ({@code detail.label}) on the multi select combo box when the user clicks the label of
     * one of its chips (not its remove button), without opening the dropdown.
     */
    public static void fireChipClickEvent(Element comboBox) {
        comboBox.executeJs("""
                const el = $0;
                if (!el._hasChipClickListener) {
                  el._hasChipClickListener = true;
                  el.addEventListener('click', e => {
                    const path = e.composedPath();
                    const chip = path.find(n => n.localName === 'vaadin-multi-select-combo-box-chip');
                    if (!chip || path.some(n => n.getAttribute && n.getAttribute('part') === 'remove-button')) {
                      return;
                    }
                    e.stopPropagation();
                    el.dispatchEvent(new CustomEvent('chip-click', { detail: { label: chip.label || chip.textContent.trim() } }));
                  }, true);
                }
                """, comboBox);
    }

    // --- annotations ---

    /**
     * Fires {@code annotation-click} ({@code detail.ids}, the uuids of the annotations separated by commas) on the markdown element when
     * the user clicks a mark of an annotation: every annotation that covers the point, the innermost first. The anchor (a small
     * absolutely placed element in the same container) is moved onto the mark first, so a popover that has it as its target opens at
     * the mark. A click that ends a selection is not a click on a mark.
     */
    public static void fireAnnotationClickEvent(Element markdown, Element anchor) {
        markdown.executeJs("""
                const el = $0;
                const anchor = $1;
                if (!el._hasAnnotationClickListener) {
                  el._hasAnnotationClickListener = true;
                  el.addEventListener('click', e => {
                    const selection = window.getSelection();
                    if (selection && !selection.isCollapsed && String(selection).length > 0) {
                      return;
                    }
                    const marks = [];
                    for (let n = e.target; n && n !== el; n = n.parentElement) {
                      if (n.dataset && n.dataset.annotation) {
                        marks.push(n);
                      }
                    }
                    if (!marks.length) {
                      return;
                    }
                    const ids = [...new Set(marks.map(m => m.dataset.annotation))];
                    const host = anchor.offsetParent || anchor.parentElement;
                    const hostRect = host.getBoundingClientRect();
                    const rect = marks[0].getBoundingClientRect();
                    anchor.style.left = (rect.left - hostRect.left + host.scrollLeft) + 'px';
                    anchor.style.top = (rect.top - hostRect.top + host.scrollTop) + 'px';
                    anchor.style.width = rect.width + 'px';
                    anchor.style.height = rect.height + 'px';
                    el.dispatchEvent(new CustomEvent('annotation-click', { detail: { ids: ids.join(',') } }));
                  });
                }
                """, markdown, anchor);
    }

    /**
     * The script that works out the selection inside an element, as JSON ({@code {"text", "before", "after"}}) or an empty text. It is
     * the body of the scripts below, which have the element as {@code $0} and the number of characters around the selection as {@code $1}.
     */
    private static final String SELECTION_SNAPSHOT = """
            const snapshot = (el, around) => {
              const selection = window.getSelection();
              if (!selection || selection.rangeCount === 0 || selection.isCollapsed) {
                return '';
              }
              const range = selection.getRangeAt(0);
              if (!el.contains(range.startContainer) || !el.contains(range.endContainer)) {
                return '';
              }
              const text = String(selection);
              if (!text.trim()) {
                return '';
              }
              const before = document.createRange();
              before.selectNodeContents(el);
              before.setEnd(range.startContainer, range.startOffset);
              const start = before.toString().length;
              const all = el.textContent;
              return JSON.stringify({
                text: text,
                before: all.substring(Math.max(0, start - around), start),
                after: all.substring(start + text.length, start + text.length + around)
              });
            };
            """;

    /**
     * Part of the scripts below: paints the remembered selection with the CSS Custom Highlight API ({@code ::highlight(...)} in
     * {@code shared-styles.css}), because the context menu takes the real selection away visually (the text is still remembered, but it
     * would look as if it were not). {@code paintRemembered(range)} shows it, {@code clearRemembered()} removes it again; where the API
     * does not exist they do nothing.
     */
    private static final String REMEMBERED_HIGHLIGHT = """
            const HIGHLIGHT_NAME = 'llmc-remembered-selection';
            const clearRemembered = () => {
              if (window.CSS && CSS.highlights) {
                CSS.highlights.delete(HIGHLIGHT_NAME);
              }
            };
            const paintRemembered = range => {
              if (window.CSS && CSS.highlights && typeof Highlight !== 'undefined') {
                CSS.highlights.set(HIGHLIGHT_NAME, new Highlight(range));
              }
            };
            """;

    /**
     * Remembers the selection of the markdown element at the moment the user opens its context menu (right click, long press), before
     * the menu can take it away, and keeps it painted while the menu is open; {@link #getSelectionContext} and {@link #copySelection} use
     * the memory when nothing is selected any more. A click on the text, a key press or the use of the memory forgets it.
     */
    public static void rememberSelectionOnContextMenu(Element markdown, int around) {
        markdown.executeJs(SELECTION_SNAPSHOT + REMEMBERED_HIGHLIGHT + """
                const el = $0;
                if (!el._hasSelectionMemory) {
                  el._hasSelectionMemory = true;
                  el.addEventListener('contextmenu', () => {
                    const found = snapshot(el, $1);
                    if (found) {
                      el._rememberedSelection = found;
                      paintRemembered(window.getSelection().getRangeAt(0).cloneRange());
                    }
                  }, true);
                  el.addEventListener('mousedown', e => {
                    if (e.button === 0) {
                      el._rememberedSelection = null;
                    }
                  }, true);
                  if (!window.__rememberedSelectionReset) {
                    window.__rememberedSelectionReset = true;
                    // made in the global scope: clearRemembered would keep this element (its scope) for as long as the page lives
                    const clearPage = new Function('name', String.raw`
                        return function () { if (window.CSS && CSS.highlights) { CSS.highlights.delete(name); } };
                    `)(HIGHLIGHT_NAME);
                    document.addEventListener('mousedown', clearPage, true);
                    document.addEventListener('keydown', clearPage, true);
                  }
                }
                """, markdown, around);
    }

    /**
     * Resolves to the text the user selected inside the markdown element and some text around it, as JSON
     * ({@code {"text": ..., "before": ..., "after": ...}}), or to an empty text when nothing is selected in it. The text is the one
     * the browser shows, which is not the markdown source: the server finds it there. When the selection is gone but was
     * remembered by {@link #rememberSelectionOnContextMenu}, the remembered one is given (once).
     */
    public static PendingJavaScriptResult getSelectionContext(Element markdown, int around) {
        return markdown.executeJs(SELECTION_SNAPSHOT + REMEMBERED_HIGHLIGHT + """
                const el = $0;
                let found = snapshot(el, $1);
                if (!found && el._rememberedSelection) {
                  found = el._rememberedSelection;
                }
                el._rememberedSelection = null;
                clearRemembered();
                return found;
                """, markdown, around);
    }

    /**
     * Copies the text selected inside the markdown element (the remembered one when the selection is gone, see
     * {@link #rememberSelectionOnContextMenu}) to the clipboard of the browser.
     */
    public static void copySelection(Element markdown) {
        markdown.executeJs(SELECTION_SNAPSHOT + REMEMBERED_HIGHLIGHT + """
                const el = $0;
                let found = snapshot(el, 0) || el._rememberedSelection;
                if (found) {
                  navigator.clipboard.writeText(JSON.parse(found).text);
                }
                clearRemembered();
                """, markdown);
    }

    /** The event {@link #watchOpenToken} fires on the text area; its detail has {@code open}, {@code query}, {@code start}, {@code end}. */
    public static final String OPEN_TOKEN_EVENT = "open-token";

    /**
     * Tells the server what is typed after an opening token ({@code [[}) that the text before the cursor of the text area ends
     * in: the event {@link #OPEN_TOKEN_EVENT} with {@code open} true, the {@code query} (the text between the token and the
     * cursor) and its {@code start} and {@code end} in the text, or with {@code open} false once the cursor is no longer in such
     * a place (the closing token, a line break or a selection came in between). Fired a moment after typing or moving the
     * cursor, and only when that changed. While options of the suggestions are shown (elements matching {@code optionSelector}),
     * the arrow keys move a mark between them ({@code data-active}), Enter or Tab clicks the marked one and Escape closes the
     * suggestions until something else is typed.
     *
     * @param open  the opening token, {@code [[}
     * @param close the closing token, {@code ]]}
     */
    public static void watchOpenToken(Element textArea, String open, String close, String optionSelector) {
        textArea.executeJs("""
                const ta = $0, open = $1, close = $2, selector = $3, eventName = $4;
                if (ta.__openToken) return;
                ta.__openToken = true;
                const input = () => ta.inputElement || ta.querySelector('textarea');
                let last = null, dismissed = null, timer = null;
                const send = d => {
                  const key = d ? d.query + '@' + d.start : null;
                  if (key === last) return;
                  last = key;
                  if (key !== dismissed) dismissed = null;
                  if (dismissed !== null) return;
                  ta.dispatchEvent(new CustomEvent(eventName, { detail: d
                      ? { open: true, query: d.query, start: d.start, end: d.end }
                      : { open: false, query: '', start: -1, end: -1 } }));
                };
                const check = () => {
                  const el = input();
                  if (!el || el.selectionStart !== el.selectionEnd) { send(null); return; }
                  const caret = el.selectionStart, before = el.value.slice(0, caret);
                  const at = before.lastIndexOf(open);
                  if (at < 0) { send(null); return; }
                  const typed = before.slice(at + open.length);
                  if (typed.includes(close) || typed.includes(close.charAt(0)) || typed.includes(open.charAt(0)) || typed.includes('\\n')) {
                    send(null);
                    return;
                  }
                  send({ query: typed, start: at + open.length, end: caret });
                };
                const later = () => { clearTimeout(timer); timer = setTimeout(check, 120); };
                ta.addEventListener('input', later);
                ta.addEventListener('click', later);
                ta.addEventListener('keyup', e => { if (['ArrowLeft', 'ArrowRight', 'Home', 'End', 'PageUp', 'PageDown'].includes(e.key)) later(); });
                ta.addEventListener('focusin', () => { last = undefined; later(); });
                ta.addEventListener('keydown', e => {
                  if (last === null || dismissed !== null) return;
                  const options = [...document.querySelectorAll(selector)];
                  if (!options.length) return;
                  let i = options.findIndex(o => o.hasAttribute('data-active'));
                  if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                    e.preventDefault();
                    e.stopPropagation();
                    options.forEach(o => o.removeAttribute('data-active'));
                    i = e.key === 'ArrowDown' ? (i + 1) % options.length : (i <= 0 ? options.length - 1 : i - 1);
                    options[i].setAttribute('data-active', '');
                    options[i].scrollIntoView({ block: 'nearest' });
                  } else if ((e.key === 'Enter' || e.key === 'Tab') && i >= 0 && !e.ctrlKey && !e.metaKey && !e.shiftKey) {
                    e.preventDefault();
                    e.stopPropagation();
                    options[i].click();
                  } else if (e.key === 'Escape') {
                    e.preventDefault();
                    e.stopPropagation();
                    const key = last;
                    send(null);
                    dismissed = key;
                    last = key;
                  }
                }, true);
                """, textArea, open, close, optionSelector, OPEN_TOKEN_EVENT);
    }

    /**
     * Replaces the text from {@code start} to {@code end} of the text area with {@code text}, puts the cursor after it, focuses
     * the text area and tells the field (an {@code input} and a {@code change} event, so the server gets the value). When the
     * text ends with {@code close} and the text after {@code end} already starts with it, it is not doubled: the cursor goes
     * after the one that is there.
     */
    public static void replaceTextAreaRange(Element textArea, int start, int end, String text, String close) {
        textArea.executeJs("""
                const ta = $0, start = $1, end = $2, close = $4;
                let text = $3;
                const el = ta.inputElement || ta.querySelector('textarea');
                if (!el) return;
                const value = el.value;
                let skip = 0;
                if (close && text.endsWith(close) && value.slice(end, end + close.length) === close) {
                  text = text.slice(0, -close.length);
                  skip = close.length;
                }
                el.value = value.slice(0, start) + text + value.slice(end);
                const caret = start + text.length + skip;
                el.focus();
                el.setSelectionRange(caret, caret);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                """, textArea, start, end, text, close);
    }

    /**
     * Resolves to {@code start;end}, the selection in the text area.
     */
    public static PendingJavaScriptResult getTextAreaSelection(Element textArea) {
        return textArea.executeJs("""
                const input = $0.inputElement || $0.querySelector('textarea');
                return input ? input.selectionStart + ';' + input.selectionEnd : '';
                """, textArea);
    }

    /**
     * Flashes the marks of the annotation inside the element.
     */
    public static void flashAnnotation(Element markdown, String uuid) {
        markdown.executeJs("""
                requestAnimationFrame(() => {
                  const marks = $0.querySelectorAll('[data-annotation="' + $1 + '"]');
                  if (marks.length) {
                    marks[0].scrollIntoView({block: 'center'});
                  }
                  marks.forEach(m => m.animate([{outline: '3px solid var(--lumo-warning-color)'}, {outline: '3px solid transparent'}],
                                               {duration: 1500}));
                });
                """, markdown, uuid);
    }

    /**
     * Lights up together the note in the margin and the marks of its passage: the pointer over a mark lights the notes of the
     * annotations it is part of, the pointer over a note lights its marks. The listeners are added once to the elements.
     *
     * @param markdown the text, whose marks have the uuid of their annotation in {@code data-annotation}
     * @param margin   the column of the notes, whose notes have it in {@code data-annotation-id}
     */
    public static void linkMarginNotes(Element markdown, Element margin) {
        markdown.executeJs("""
                const text = $0;
                const margin = $1;
                if (!margin || text._marginLinked) {
                  // the phone layout has no margin: its column is never added to the card
                  return;
                }
                text._marginLinked = true;
                const lit = 'annotation-lit';
                const clear = () => {
                  text.querySelectorAll('.' + lit).forEach(n => n.classList.remove(lit));
                  margin.querySelectorAll('.' + lit).forEach(n => n.classList.remove(lit));
                };
                text.addEventListener('mouseover', e => {
                  clear();
                  for (let n = e.target; n && n !== text; n = n.parentElement) {
                    if (n.dataset && n.dataset.annotation) {
                      const note = margin.querySelector('[data-annotation-id="' + n.dataset.annotation + '"]');
                      if (note) {
                        note.classList.add(lit);
                      }
                    }
                  }
                });
                text.addEventListener('mouseleave', clear);
                margin.addEventListener('mouseover', e => {
                  clear();
                  const note = e.target.closest ? e.target.closest('[data-annotation-id]') : null;
                  if (note) {
                    note.classList.add(lit);
                    text.querySelectorAll('[data-annotation="' + note.dataset.annotationId + '"]').forEach(m => m.classList.add(lit));
                  }
                });
                margin.addEventListener('mouseleave', clear);
                """, markdown, margin);
    }

    /**
     * Brings the note of the annotation in the margin into view and flashes it.
     */
    public static void flashMarginNote(Element margin, String uuid) {
        margin.executeJs("""
                requestAnimationFrame(() => {
                  const note = $0.querySelector('[data-annotation-id="' + $1 + '"]');
                  if (note) {
                    note.scrollIntoView({block: 'nearest'});
                    note.animate([{outline: '3px solid var(--lumo-warning-color)'}, {outline: '3px solid transparent'}], {duration: 1500});
                  }
                });
                """, margin, uuid);
    }

    // --- tab sheet ---

    /**
     * Calls {@code onScrollToEnd()} on the server when the tab sheet content is scrolled to the end.
     */
    public static void notifyTabSheetScrolledToEnd(Element tabSheet) {
        tabSheet.executeJs("""
                var self = $0;
                var el = self.querySelector("vaadin-horizontal-layout");
                if (el) {
                    el.addEventListener("scroll", function(e) {
                        if(el.scrollTop + el.clientHeight === el.scrollHeight) {
                            self.$server.onScrollToEnd();
                        }
                    });
                }""", tabSheet);
    }

    /**
     * Fires {@code myscroll} ({@code detail}: {@code scrollTop,scrollLeft}) on the tab sheet when its content scrolls.
     */
    public static void fireTabSheetScrollEvent(Element tabSheet) {
        tabSheet.executeJs("""
                var el = $0;
                el.querySelector("vaadin-horizontal-layout").addEventListener('scroll', e => {
                    const event = new CustomEvent('myscroll', { detail: e.target.scrollTop + ',' + e.target.scrollLeft });
                    el.dispatchEvent(event);
                })""", tabSheet);
    }

    // --- swipe ---

    /**
     * Fires {@code swipe} ({@code detail}: {@code left} or {@code right}) on the element when a finger is drawn across it sideways:
     * far enough, quickly enough, and mostly horizontally. A touch that starts in a box that takes the finger itself (a field, a
     * table, anything that scrolls sideways) is left alone. Done once for an element.
     */
    public static void fireSwipeEvents(Element element) {
        element.executeJs("""
                var el = $0;
                if (el.__swipeEvents) { return; }
                el.__swipeEvents = true;
                var start = null;
                var own = ['INPUT', 'TEXTAREA', 'SELECT', 'VAADIN-GRID', 'VAADIN-TEXT-FIELD', 'VAADIN-TEXT-AREA', 'VAADIN-COMBO-BOX',
                    'VAADIN-SELECT', 'VAADIN-SLIDER', 'VAADIN-RICH-TEXT-EDITOR', 'VAADIN-TABS', 'VAADIN-TAB-SHEET'];
                function takesFinger(event) {
                    var path = event.composedPath();
                    for (var i = 0; i < path.length && path[i] !== el; i++) {
                        var node = path[i];
                        if (!(node instanceof HTMLElement)) { continue; }
                        if (own.indexOf(node.tagName) >= 0 || node.isContentEditable) { return true; }
                        var overflow = getComputedStyle(node).overflowX;
                        if ((overflow === 'auto' || overflow === 'scroll') && node.scrollWidth > node.clientWidth + 1) { return true; }
                    }
                    return false;
                }
                el.addEventListener('touchstart', function (e) {
                    start = e.touches.length === 1 && !takesFinger(e)
                        ? { x: e.touches[0].clientX, y: e.touches[0].clientY, time: Date.now() } : null;
                }, { passive: true });
                el.addEventListener('touchcancel', function () { start = null; }, { passive: true });
                el.addEventListener('touchend', function (e) {
                    if (!start) { return; }
                    var from = start;
                    start = null;
                    var dx = e.changedTouches[0].clientX - from.x;
                    var dy = e.changedTouches[0].clientY - from.y;
                    if (Math.abs(dx) < 80 || Math.abs(dx) < 2 * Math.abs(dy) || Date.now() - from.time > 700) { return; }
                    el.dispatchEvent(new CustomEvent('swipe', { detail: dx < 0 ? 'left' : 'right' }));
                }, { passive: true });
                """, element);
    }

    // --- two-pane dialog ---

    /**
     * Fires {@code organise-key} ({@code detail}: {@code ArrowLeft}, {@code ArrowRight}, {@code Enter}, {@code Backspace},
     * {@code Insert}, {@code Space}, {@code Shift+ArrowUp}, {@code Shift+ArrowDown}) on the grid when the user presses one of the
     * keys in it; the key combinations of {@code actions} fire it with the id of the action as the {@code detail}. The keys are caught before the grid sees them, so Left / Right do not move the focus between the cells and Enter
     * does not toggle the checkbox of the row; Up / Down (with or without Shift) are left to the grid, which moves between the
     * rows. Any other key with Ctrl, Alt or Meta, and a key typed in a field, are left alone. The listener is added once for a
     * grid, a later call only replaces the actions.
     *
     * @param actions JSON object, canonical key combination ({@code KeyCombo}) to the id of the action
     */
    public static void fireOrganiseKeys(Element grid, String actions) {
        grid.executeJs(KEY_COMBO + """
                var el = $0;
                el.__organiseActions = JSON.parse($1);
                if (el.__organiseKeys) { return; }
                el.__organiseKeys = true;
                var caught = ['ArrowLeft', 'ArrowRight', 'Enter', 'Backspace', 'Insert', ' '];
                el.addEventListener('keydown', function (e) {
                    if (e.isComposing) { return; }
                    var path = e.composedPath();
                    for (var i = 0; i < path.length && path[i] !== el; i++) {
                        var tag = path[i].tagName;
                        if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || path[i].isContentEditable) { return; }
                    }
                    var action = e.repeat ? null : el.__organiseActions[window.llmcKeyCombo(e)];
                    if (action) {
                        e.preventDefault();
                        e.stopPropagation();
                        el.dispatchEvent(new CustomEvent('organise-key', { detail: action }));
                        return;
                    }
                    if (e.ctrlKey || e.altKey || e.metaKey) { return; }
                    if (e.shiftKey && (e.key === 'ArrowUp' || e.key === 'ArrowDown')) {
                        el.dispatchEvent(new CustomEvent('organise-key', { detail: 'Shift+' + e.key }));
                        return;
                    }
                    if (e.shiftKey || caught.indexOf(e.key) < 0) { return; }
                    e.preventDefault();
                    e.stopPropagation();
                    el.dispatchEvent(new CustomEvent('organise-key', { detail: e.key === ' ' ? 'Space' : e.key }));
                }, true);
                """, grid, actions);
    }

    /**
     * Puts the keyboard focus into a cell of the grid (the host element of a {@code vaadin-grid} can't take the focus itself, so
     * {@code focus()} on it does nothing and the focus would stay in the other pane): the row with the {@code index}. Scrolls to
     * the row and tries again until the rows are rendered and the cell has the focus.
     */
    public static void focusOrganiseGrid(Element grid, int index) {
        grid.executeJs("""
                var el = $0;
                var index = $1;
                var tries = 0;
                if (el.scrollToIndex) { el.scrollToIndex(index); }
                var timer = setInterval(function () {
                    var rows = (el._getRenderedRows ? el._getRenderedRows() : []).filter(function (r) { return !r.hidden; });
                    var row = rows.filter(function (r) { return r.index === index; })[0]
                        || rows.sort(function (a, b) { return a.index - b.index; })[0];
                    var cell = row ? row.children[0] : null;
                    if (cell) { cell.focus(); }
                    if ((cell && el.contains(document.activeElement)) || ++tries > 20) { clearInterval(timer); }
                }, 30);
                """, grid, index);
    }

    // --- keyboard shortcuts ---

    /**
     * Turns a keydown event into the canonical key combination ({@code KeyCombo}): the modifiers {@code Ctrl},
     * {@code Alt}, {@code Shift}, {@code Meta} in that order, then the key (a character in lower case, {@code Space} or a
     * name such as {@code Enter}); {@code Shift} is left out for a character that is no letter or digit. Returns null for a
     * modifier alone and for a character typed with AltGr.
     */
    private static final String KEY_COMBO = PAGE_LISTENER + """
            window.llmcKeyCombo = window.llmcKeyCombo || new Function('e', String.raw`
                var key = e.key;
                if (!key || ['Control', 'Shift', 'Alt', 'Meta', 'AltGraph', 'Dead', 'Unidentified', 'CapsLock', 'OS'].indexOf(key) >= 0) { return null; }
                if (e.getModifierState && e.getModifierState('AltGraph')) { return null; }
                if (e.altKey && /^(Key[A-Z]|Digit[0-9])$/.test(e.code || '')) {
                    // Option/Alt composes another character on some keyboards, the physical key is what the user means
                    key = e.code.charAt(e.code.length - 1);
                } else if ((e.ctrlKey || e.metaKey) && /^Key[A-Z]$/.test(e.code || '') && !/^[\\x00-\\x7f]$/.test(key)) {
                    // a layout that types no Latin letter (Cyrillic, Greek...): Ctrl+S is still the key where the S is
                    key = e.code.charAt(3);
                }
                if (key === ' ') { key = 'Space'; }
                else if (Array.from(key).length === 1) { key = key.toLowerCase(); }
                var shift = e.shiftKey && !(Array.from(key).length === 1 && !/[\\p{L}\\p{N}]/u.test(key));
                return (e.ctrlKey ? 'Ctrl+' : '') + (e.altKey ? 'Alt+' : '') + (shift ? 'Shift+' : '') + (e.metaKey ? 'Meta+' : '') + key;
            `);
            """;

    /**
     * Keeps the browser from selecting the text between two clicks when Shift is held on a check box with the class
     * {@code boxClass} inside the element (the click still ticks the box). Done once for an element.
     */
    public static void noTextSelectionOnShiftClick(Element element, String boxClass) {
        element.executeJs("""
                var el = $0;
                if (el.__noShiftSelection) { return; }
                el.__noShiftSelection = true;
                el.addEventListener('mousedown', function (e) {
                    if (e.shiftKey && e.target.classList && e.target.classList.contains($1)) { e.preventDefault(); }
                }, true);
                """, element, boxClass);
    }

    /**
     * Makes the element fire {@code llmc-shortcut} ({@code detail}: the id of the action) when the user presses the
     * key of an action. The keys are the page wide map in {@code window.llmcKeys} ({@link #setShortcutKeys}), so
     * a change of the settings reaches the open tabs. The shortcut fires only while the element is visible (the tab is
     * the open one) and no other window has the focus or covers it (a dialog over the page); a key without Ctrl, Alt or Meta fires only
     * when no input has the focus. On a Mac a combination with Cmd that no action has fires the action of the same combination with
     * Ctrl. Done once for an element.
     *
     * @param keys JSON object, action id to canonical key combination
     */
    public static void fireShortcutEvents(Element element, String keys) {
        element.executeJs(KEY_COMBO + """
                var el = $0;
                window.llmcKeys = JSON.parse($1);
                if (el.__shortcutHandler) { return; }
                var handler = function (e) {
                    if (e.defaultPrevented || e.isComposing || e.repeat || el.getClientRects().length === 0) { return; }
                    var combo = window.llmcKeyCombo(e);
                    if (!combo) { return; }
                    var keys = window.llmcKeys || {};
                    var find = function (c) { return Object.keys(keys).find(function (k) { return keys[k] === c; }); };
                    var id = find(combo);
                    if (!id && e.metaKey && !e.ctrlKey && /Mac/.test(navigator.platform || '')) {
                        // on a Mac Cmd is what Ctrl is elsewhere (Cmd+S is the browser's save), and a keyboard may swap the two
                        id = find('Ctrl+' + combo.replace('Meta+', ''));
                    }
                    if (!id) { return; }
                    var active = document.activeElement;
                    // the keys belong to the window that has the focus, else to the last one that covers the page
                    var modal = Array.from(document.querySelectorAll('vaadin-dialog[opened], vaadin-confirm-dialog[opened]')).filter(function (d) { return !d.modeless; });
                    var front = active && active.closest && active.closest('vaadin-dialog[opened], vaadin-confirm-dialog[opened]') || modal[modal.length - 1];
                    if (front && !front.contains(el)) { return; }
                    while (active && active.shadowRoot && active.shadowRoot.activeElement) { active = active.shadowRoot.activeElement; }
                    if (!/(Ctrl|Alt|Meta)\\+./.test(combo)) {
                        if (active && (['INPUT', 'TEXTAREA', 'SELECT'].indexOf(active.tagName) >= 0 || active.isContentEditable)) { return; }
                    }
                    // a field sends its value to the server on change (when it loses the focus): what the user typed must be there first
                    var field = active && active.closest ? active.closest('vaadin-text-area, vaadin-text-field') : null;
                    if (field) { field.dispatchEvent(new Event('change', { bubbles: true })); }
                    e.preventDefault();
                    e.stopPropagation();
                    el.dispatchEvent(new CustomEvent('llmc-shortcut', { detail: id }));
                };
                el.__shortcutHandler = handler;
                window.llmcOnPage(document, 'keydown', el, '__shortcutHandler', true);
                """, element, keys);
    }

    /**
     * The script that picks the most visible of {@code elements}: the one with the largest height inside the viewport and the scrolling
     * areas around it. Leaves the index in {@code best}, -1 when none is visible.
     */
    private static final String MOST_VISIBLE = """
            let best = -1;
            let bestHeight = 0;
            elements.forEach((el, index) => {
              if (!el || !el.isConnected) {
                return;
              }
              const rect = el.getBoundingClientRect();
              let top = Math.max(rect.top, 0);
              let bottom = Math.min(rect.bottom, window.innerHeight);
              for (let parent = el.parentElement; parent; parent = parent.parentElement) {
                if (parent.scrollHeight > parent.clientHeight && getComputedStyle(parent).overflowY !== 'visible') {
                  const box = parent.getBoundingClientRect();
                  top = Math.max(top, box.top);
                  bottom = Math.min(bottom, box.bottom);
                }
              }
              if (bottom - top > bestHeight) {
                bestHeight = bottom - top;
                best = index;
              }
            });
            """;

    /**
     * Finds out which of the elements the user means: the one that holds the text the user has selected, else the one that
     * is the most visible (the largest part of it inside the viewport and the scrolling areas around it).
     *
     * @return the index in {@code candidates} of the first element that contains the start of the selection, else of the
     * most visible element, -1 when nothing is selected and no element is visible
     */
    public static PendingJavaScriptResult selectionOwner(Element anchor, List<Element> candidates) {
        return anchor.executeJs("""
                const elements = [""" + placeholders(candidates) + """
                ];
                const selection = window.getSelection();
                if (selection && selection.rangeCount > 0 && !selection.isCollapsed) {
                  const node = selection.getRangeAt(0).startContainer;
                  const owner = elements.findIndex(el => el && el.contains(node));
                  if (owner >= 0) {
                    return owner;
                  }
                }
                """ + MOST_VISIBLE + """
                return best;
                """, concat(anchor, candidates));
    }

    /**
     * Finds out which of the elements is the most visible: the largest part of it inside the viewport and the scrolling areas
     * around it.
     *
     * @return the index in {@code candidates}, -1 when no element is visible
     */
    public static PendingJavaScriptResult mostVisible(Element anchor, List<Element> candidates) {
        return anchor.executeJs("""
                const elements = [""" + placeholders(candidates) + """
                ];
                """ + MOST_VISIBLE + """
                return best;
                """, concat(anchor, candidates));
    }

    /** {@code $2,$3...}: the references to the candidates in the arguments of a script ({@code $0} is the anchor). */
    private static String placeholders(List<Element> candidates) {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            list.append(i == 0 ? "" : ",").append('$').append(i + 1);
        }
        return list.toString();
    }

    private static Object[] concat(Element first, List<Element> rest) {
        List<Object> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
        return all.toArray();
    }

    /**
     * Replaces the keys of the shortcuts on the page (the open tabs use them from the next key on).
     *
     * @param keys JSON object, action id to canonical key combination
     */
    public static void setShortcutKeys(Page page, String keys) {
        page.executeJs("window.llmcKeys = JSON.parse($0);", keys);
    }

    /**
     * Records the next key combination the user presses: fires {@code key-recorded} ({@code detail}: the canonical
     * combination) on the element, or {@code key-record-cancelled} when the user clicks anywhere first. The key press does
     * nothing else (not even in the browser). Pressing a modifier alone waits for the key.
     */
    public static void recordKeyCombo(Element element) {
        element.executeJs(KEY_COMBO + """
                var el = $0;
                if (el.__keyRecorder) { el.__keyRecorder(null); }
                var finish = function (combo) {
                    window.removeEventListener('keydown', onKey, true);
                    window.removeEventListener('mousedown', onMouse, true);
                    el.__keyRecorder = null;
                    el.dispatchEvent(new CustomEvent(combo ? 'key-recorded' : 'key-record-cancelled', { detail: combo }));
                };
                var onKey = function (e) {
                    e.preventDefault();
                    e.stopPropagation();
                    var combo = window.llmcKeyCombo(e);
                    if (combo) { finish(combo); }
                };
                var onMouse = function () { finish(null); };
                el.__keyRecorder = finish;
                window.addEventListener('keydown', onKey, true);
                window.addEventListener('mousedown', onMouse, true);
                """, element);
    }

    /**
     * Gives the element the focus once the browser has rendered it and a menu that was just closed has given the focus
     * back to its button (a focus asked for from the server right away is lost to one of them): tries again until it has it.
     */
    public static void focusAfterRender(Element element) {
        element.executeJs("""
                var el = $0;
                var tries = 0;
                var timer = setInterval(function () {
                    el.focus();
                    var active = document.activeElement;
                    while (active && active.shadowRoot && active.shadowRoot.activeElement) { active = active.shadowRoot.activeElement; }
                    if (el.contains(active) || ++tries > 20) { clearInterval(timer); }
                }, 50);
                """, element);
    }

    /**
     * Gives the element the focus when a closing popover left it nowhere (on the page body or still in the popover), so the
     * keyboard goes on where the user was.
     */
    public static void focusIfFocusLost(Element element) {
        element.executeJs("""
                var el = $0;
                setTimeout(function () {
                    var active = document.activeElement;
                    if (!active || active === document.body || (active.closest && active.closest('vaadin-popover-overlay'))) { el.focus(); }
                }, 50);
                """, element);
    }

    /**
     * Enter in a field inside the element moves the focus to the first field of the next row, in the browser, so what is
     * typed right after it lands there and not in the field left (a focus asked for from the server comes a round trip
     * late). The text of the field reached is selected, so typing replaces it; the field left sends its value as on blur.
     * Enter in the last row, or with a modifier key, does what it did. Once per element; it lasts while the element is in
     * the page and holds for rows and fields added later.
     *
     * @param rowSelector   the CSS selector of a row inside the element
     * @param fieldSelector the CSS selector of a field inside a row (a Vaadin field or an input)
     */
    public static void enterMovesToNextRow(Element element, String rowSelector, String fieldSelector) {
        element.executeJs("""
                var el = $0;
                el.__llmcEnterRows = $1;
                el.__llmcEnterFields = $2;
                if (el.__llmcEnterNext) { return; }
                el.__llmcEnterNext = true;
                el.addEventListener('keydown', function (e) {
                    if (e.key !== 'Enter' || e.isComposing || e.shiftKey || e.ctrlKey || e.altKey || e.metaKey) { return; }
                    var path = e.composedPath();
                    var field = null;
                    for (var i = 0; i < path.length && path[i] !== el; i++) {
                        if (path[i].matches && path[i].matches(el.__llmcEnterFields)) { field = path[i]; break; }
                    }
                    var row = field && field.closest(el.__llmcEnterRows);
                    if (!row) { return; }
                    var rows = Array.from(el.querySelectorAll(el.__llmcEnterRows));
                    for (var r = rows.indexOf(row) + 1; r < rows.length; r++) {
                        var next = rows[r].querySelector(el.__llmcEnterFields);
                        if (next) {
                            e.preventDefault();
                            e.stopPropagation();
                            next.focus();
                            var input = next.inputElement || (next.querySelector && next.querySelector('input')) || next;
                            if (input.select) { input.select(); }
                            return;
                        }
                    }
                });
                """, element, rowSelector, fieldSelector);
    }

    // --- activity (the time of the writing statistics) ---

    /**
     * Tells the element, with the event {@code llmc-visibility} (the detail is true or false), whether the page of the
     * browser is visible: now, and on every change. A document left open in a hidden tab does not count as open. Calling it again
     * replaces the earlier watch.
     */
    public static void watchPageVisibility(Element element) {
        element.executeJs(PAGE_LISTENER + """
                var el = $0;
                if (el.__visibilityWatch) { el.__visibilityWatch(); }
                var send = function () {
                    el.dispatchEvent(new CustomEvent('llmc-visibility', { detail: !document.hidden }));
                };
                el.__visibilitySend = send;
                var listener = window.llmcOnPage(document, 'visibilitychange', el, '__visibilitySend', false);
                el.__visibilityWatch = function () {
                    document.removeEventListener('visibilitychange', listener, false);
                    el.__visibilityWatch = null;
                };
                send();
                """, element);
    }

    /**
     * Stops {@link #watchPageVisibility}.
     */
    public static void unwatchPageVisibility(Element element) {
        element.executeJs("if ($0.__visibilityWatch) { $0.__visibilityWatch(); }", element);
    }

    /**
     * Tells the element, with the event {@code llmc-typing} (the detail is true or false), whether the user is typing in
     * the text area: true on a key after an idle time, again at most once a minute while the keys go on (the server treats a
     * silence longer than the cut-off as idle, so a long run of typing must be heard now and then), false when the last key was
     * {@code cutoffMillis} ago. Only the keys of the text areas that were watched count; the mouse and the scrolling are reading.
     *
     * @param element      the element the events are fired on
     * @param textArea     the editor of a part (its element)
     * @param cutoffMillis the time after the last key when the user is idle
     */
    public static void watchTyping(Element element, Element textArea, int cutoffMillis) {
        element.executeJs("""
                var el = $0, area = $1, cutoff = $2;
                var state = el.__typing;
                if (!state) {
                    state = el.__typing = { areas: [], typing: false, timer: null, sent: 0 };
                }
                var send = function (typing) {
                    state.typing = typing;
                    state.sent = Date.now();
                    el.dispatchEvent(new CustomEvent('llmc-typing', { detail: typing }));
                };
                if (area.__typingHandler) { return; }
                area.__typingHandler = function (e) {
                    if (e.isComposing && e.key === 'Process') { return; }
                    if (!state.typing || Date.now() - state.sent > 60000) { send(true); }
                    clearTimeout(state.timer);
                    state.timer = setTimeout(function () { state.timer = null; send(false); }, cutoff);
                };
                area.addEventListener('keydown', area.__typingHandler);
                state.areas.push(area);
                """, element, textArea, cutoffMillis);
    }

    /**
     * Stops watching the keys of an editor; when it was the last one the user is idle.
     */
    public static void unwatchTyping(Element element, Element textArea) {
        element.executeJs("""
                var el = $0, area = $1, state = el.__typing;
                if (!state) { return; }
                if (area.__typingHandler) {
                    area.removeEventListener('keydown', area.__typingHandler);
                    area.__typingHandler = null;
                }
                state.areas = state.areas.filter(function (a) { return a !== area; });
                if (state.areas.length === 0) {
                    clearTimeout(state.timer);
                    state.timer = null;
                    if (state.typing) {
                        state.typing = false;
                        el.dispatchEvent(new CustomEvent('llmc-typing', { detail: false }));
                    }
                }
                """, element, textArea);
    }

    // --- desktop notifications ---

    /**
     * Tells the element, with the event {@code llmc-notification-permission} (the detail is {@code {state, requested}}), what the
     * browser lets the page do with notifications: now, and when the element is clicked ({@code state}: {@code granted},
     * {@code denied}, {@code default} when the browser has not been asked, or {@code unsupported} when the browser has no
     * notifications or the page is not served over HTTPS or from localhost). A click on the element (a button) asks the browser for the
     * permission when it has not been asked yet, from this very click, which browsers require ({@code requested} is true for the events
     * that follow a click). The permission belongs to the browser, not to the user. Calling it again replaces the earlier watch.
     */
    public static void watchNotificationPermission(Element element) {
        element.executeJs("""
                var el = $0;
                if (el.__notificationWatch) { el.__notificationWatch(); }
                var state = function () {
                    if (!('Notification' in window) || !window.isSecureContext) { return 'unsupported'; }
                    return Notification.permission;
                };
                var send = function (requested) {
                    el.dispatchEvent(new CustomEvent('llmc-notification-permission',
                        { detail: { state: state(), requested: requested } }));
                };
                var onClick = function () {
                    if (state() !== 'default') { send(true); return; }
                    var done = function () { send(true); };
                    var result = Notification.requestPermission(done);
                    if (result && result.then) { result.then(done); }
                };
                el.addEventListener('click', onClick);
                el.__notificationWatch = function () {
                    el.removeEventListener('click', onClick);
                    el.__notificationWatch = null;
                };
                send(false);
                """, element);
    }

    /**
     * Stops {@link #watchNotificationPermission}.
     */
    public static void unwatchNotificationPermission(Element element) {
        element.executeJs("if ($0.__notificationWatch) { $0.__notificationWatch(); }", element);
    }

    /**
     * Shows a desktop notification of the browser. Nothing is shown unless the browser allows it and the user is not looking at
     * the page (the tab is hidden or the window has no focus), a notification about what is on the screen is noise. Clicking it brings the
     * page to the front.
     *
     * @param tag   a notification with the same tag replaces the earlier one
     * @param force show it also when the page is in front (the test button)
     * @return what happened: {@code shown}, {@code focused} (the user is looking at the page), or why nothing was shown:
     * {@code denied}, {@code default} (the browser was not asked), {@code unsupported} or {@code error}
     */
    public static PendingJavaScriptResult showDesktopNotification(Page page, String title, String body, String tag, boolean force) {
        return page.executeJs("""
                var title = $0, body = $1, tag = $2, force = $3;
                if (!('Notification' in window) || !window.isSecureContext) { return 'unsupported'; }
                if (Notification.permission !== 'granted') { return Notification.permission; }
                if (!force && !document.hidden && document.hasFocus()) { return 'focused'; }
                try {
                    var n = new Notification(title, { body: body, tag: tag });
                    n.onclick = function () { window.focus(); n.close(); };
                } catch (e) {
                    // browsers on phones only show them through a service worker
                    if (!navigator.serviceWorker) { return 'error'; }
                    navigator.serviceWorker.getRegistration().then(function (registration) {
                        if (registration) { registration.showNotification(title, { body: body, tag: tag }); }
                    });
                }
                return 'shown';
                """, title, body, tag, force);
    }

    // --- help assistant ---

    /** The sessionStorage key of the problems the browser keeps for the help assistant. */
    private static final String PROBLEMS_KEY = BuildInfo.current().setting("problems");

    /**
     * Adds a problem (a JSON object) to the ones the browser tab keeps in its sessionStorage, the last {@code keep} of
     * them: they survive a reload of the page, which the session's own copy does not outlive a new session.
     */
    public static void rememberProblem(Page page, String json, int keep) {
        page.executeJs("""
                try {
                  const list = JSON.parse(sessionStorage.getItem($0) || '[]');
                  list.push(JSON.parse($1));
                  sessionStorage.setItem($0, JSON.stringify(list.slice(-$2)));
                } catch (e) {}
                """, PROBLEMS_KEY, json, keep);
    }

    /** The problems the browser tab kept, as the text of a JSON array (empty when there are none or storage is blocked). */
    public static PendingJavaScriptResult readRememberedProblems(Page page) {
        return page.executeJs("""
                try { return sessionStorage.getItem($0) || '[]'; } catch (e) { return '[]'; }
                """, PROBLEMS_KEY);
    }

    /**
     * Makes the links inside the element (also those added later, like the answers of the help assistant) open in a
     * new tab, so that following a link does not leave the application.
     */
    public static void openLinksInNewTab(Element element) {
        element.executeJs("""
                if ($0.__linksInNewTab) return;
                $0.__linksInNewTab = true;
                $0.addEventListener('click', e => {
                  const link = e.composedPath().find(n => n.tagName === 'A' && n.href);
                  if (link && /^https?:/.test(link.href)) {
                    e.preventDefault();
                    window.open(link.href, '_blank', 'noopener');
                  }
                });
                """, element);
    }

    /**
     * Moves the children of {@code root} sideways while {@code anchor} (one of them) would overlap an element that
     * matches {@code selector} (which may name several, separated by commas), and back when it no longer would: the shift is the
     * custom property {@code --keep-clear-shift} of the root (a value computed at run time), which the stylesheet applies as a
     * {@code translate} to the children. The anchor goes to the right of the other elements, or to the left of them when there
     * is no room on the right. Checked again when another element is shown, hidden, moved (dragged, slid) or resized,
     * when the anchor changes place (a dialog puts it into another corner) and when the window is resized; not while another
     * element is dragged (attribute {@code data-dragging}, {@link #makeDraggable}): the anchor moves once, when it is dropped. Not on
     * a phone's width, where the layout is different. It lasts while the root is in the page: when the root has left it, the
     * page keeps nothing of it (call it again for a root that is put back).
     */
    public static void keepClearOf(Element root, Element anchor, String selector) {
        root.executeJs(PAGE_LISTENER + """
                const root = $0, anchor = $1, selector = $2;
                if (root.__keepClear) return;
                root.__keepClear = true;
                const gap = 8;
                let shift = 0, frame = 0;
                const watched = new WeakSet();
                const resize = new ResizeObserver(() => schedule());
                const update = () => {
                  frame = 0;
                  const others = [...document.querySelectorAll(selector)];
                  for (const other of others) {
                    if (!watched.has(other)) { resize.observe(other); watched.add(other); }
                  }
                  // another element is being dragged: the anchor stays until it is dropped, it is not pushed along
                  if (others.some(o => o.hasAttribute('data-dragging'))) return;
                  let next = 0;
                  if (anchor.getClientRects().length && window.innerWidth >= 768) {
                    // where the anchor stands without the shift: the offsets of a fixed element ignore its translate, the bounding box would
                    // be taken in the middle of the slide and make the shift swing back and forth
                    const left = anchor.offsetLeft, right = left + anchor.offsetWidth;
                    const top = anchor.offsetTop, bottom = top + anchor.offsetHeight;
                    const rects = others.filter(o => !o.hidden && o.getClientRects().length).map(o => o.getBoundingClientRect())
                        .filter(o => top < o.bottom + gap && bottom > o.top - gap);
                    // past one element the anchor can meet the next one: go on in the same direction until it is clear of all
                    const clear = toRight => {
                      let by = 0;
                      for (let i = 0; i <= rects.length; i++) {
                        const hit = rects.find(o => left + by < o.right + gap && right + by > o.left - gap);
                        if (!hit) return by;
                        by = toRight ? hit.right + gap - left : hit.left - gap - right;
                      }
                      return by;
                    };
                    const toRight = clear(true), toLeft = clear(false);
                    next = right + toRight <= window.innerWidth || left + toLeft < 0 ? toRight : toLeft;
                  }
                  if (next !== shift) {
                    shift = next;
                    root.style.setProperty('--keep-clear-shift', shift + 'px');
                  }
                };
                const schedule = () => { if (!frame) frame = requestAnimationFrame(update); };
                // the listeners of the page hold the root weakly and go with it
                root.__keepClearSchedule = schedule;
                // another element that slides aside has its place only at the end of the slide
                root.__keepClearSlid = e => {
                  if (e.propertyName === 'translate' && e.target.matches && e.target.matches(selector)) schedule();
                };
                window.llmcOnPage(window, 'resize', root, '__keepClearSchedule', false);
                window.llmcOnPage(document, 'transitionend', root, '__keepClearSlid', false);
                const observer = new MutationObserver(records => {
                  if (!root.isConnected) {
                    // the root left the page: the observers of the page let go of it
                    observer.disconnect();
                    resize.disconnect();
                    root.__keepClear = false;
                    return;
                  }
                  // not the change of the shift itself
                  if (records.some(r => r.target !== root)) schedule();
                });
                observer.observe(document.body,
                    { subtree: true, attributes: true, attributeFilter: ['style', 'hidden', 'popover', 'data-dragging'] });
                schedule();
                """, root, anchor, selector);
    }

    /**
     * Keeps the children of the element (the button and the panel of the help assistant) usable while a dialog is
     * open: a dialog and its curtain are shown in the top layer of the browser, above everything on the page and
     * blocking it, so while one is open (and again whenever another opens) the children are moved into the top layer
     * after it, as manual popovers. When the last dialog closes they are put back.
     */
    public static void keepOnTopOfDialogs(Element root) {
        root.executeJs("""
                if ($0.__keepOnTop || !HTMLElement.prototype.showPopover) return;
                $0.__keepOnTop = true;
                const root = $0;
                const dialogOpen = () => !!document.querySelector('vaadin-dialog[opened], vaadin-confirm-dialog[opened]');
                const sync = () => {
                  const modal = dialogOpen();
                  for (const el of root.children) {
                    if (modal && !el.hasAttribute('hidden')) {
                      if (!el.hasAttribute('popover')) el.setAttribute('popover', 'manual');
                      try { if (el.matches(':popover-open')) el.hidePopover(); el.showPopover(); } catch (e) {}
                    } else if (el.hasAttribute('popover')) {
                      try { el.hidePopover(); } catch (e) {}
                      el.removeAttribute('popover');
                    }
                  }
                };
                // the overlay of a dialog is shown a moment after it is marked as opened
                const later = () => { sync(); setTimeout(sync, 100); };
                // a notification (also marked 'opened') is in the top layer too, and the container of the notifications stays there
                // from the first one, so it would be below the button put there later: raise it above the button again
                const raiseNotifications = () => {
                  for (const c of document.querySelectorAll('vaadin-notification-container')) {
                    try { if (c.matches(':popover-open')) { c.hidePopover(); c.showPopover(); } } catch (e) {}
                  }
                };
                new MutationObserver(records => {
                  if (records.some(r => r.target.localName === 'vaadin-dialog' || r.target.localName === 'vaadin-confirm-dialog')) {
                    later();
                    setTimeout(raiseNotifications, 150);
                  } else if (records.some(r => r.target.localName === 'vaadin-notification' && r.target.opened) && dialogOpen()) {
                    raiseNotifications();
                  }
                }).observe(document.body, { subtree: true, attributes: true, attributeFilter: ['opened'] });
                new MutationObserver(records => { if (records.some(r => r.target.parentElement === root)) later(); })
                    .observe(root, { subtree: true, attributes: true, attributeFilter: ['hidden'] });
                later();
                """, root);
    }
}
