---
label: Custom components
icon: package
order: 550
covers:
  - src/main/java/com/github/enerccio/llm/commons/ui/components/TreantTree.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/ChartJs.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/GraphView.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/MarkdownEditor.java
  - src/main/java/com/github/enerccio/llm/commons/ui/JavascriptLibrary.java
  - src/main/resources/META-INF/frontend
verified: 8e4b4ba
---

# Custom components

The library has almost no hand-written frontend code, but four components use a JavaScript library that Vaadin
doesn't ship: a tree, a chart, a graph and a Markdown editor. This page documents them, how they get their library, and
how to add another one. Plugins can use all four; a plugin can't bring a library of its own (see
[below](#components-in-plugins)).

| Component | Library | Draws | Used by |
|---|---|---|---|
| [`TreantTree`](#treanttree) | [Treant.js](https://fperucic.github.io/treant-js/) (and Raphaël) | A tree of HTML nodes. | Trees of nodes (a tree of versions, for example). |
| [`ChartJs`](#chartjs) | [Chart.js](https://www.chartjs.org/) | Bar, doughnut and other charts. | Statistics, token usage. |
| [`GraphView`](#graphview) | [Cytoscape.js](https://js.cytoscape.org/) | A graph (nodes and edges, cycles allowed). | Maps of relations (a plugin's relationship map). |
| [`MarkdownEditor`](#markdowneditor) | [@uiw/react-md-editor](https://github.com/uiwjs/react-md-editor) (React) | A Markdown editor with a toolbar and a preview. | Long texts edited as Markdown. |

The first three work the same way (the Markdown editor is a React component, see [its section](#markdowneditor)):

1. The Java class is a `Div` annotated with `@NpmPackage` (the library, downloaded by the Vaadin frontend build) and
   `@JsModule` (the connector in the platform JAR, `platform/src/main/resources/META-INF/frontend`: an add-on's place, Vaadin copies the
   files to `src/main/frontend/generated/jar-resources/` and finds the module there).
2. The connector is a small ES module that imports the library, exports a function that draws into an element and
   registers it as `window.<name>`.
3. The Java method sends the data **as JSON** to `JavascriptLibrary.<name>(element, json)`, which runs
   `window.<name>(element, JSON.parse(json))` with the component's element. All scripts the library runs are static
   methods of `JavascriptLibrary` ([User interface](ui.md#javascript)); a component never calls `executeJs` itself.
4. Drawing again with new data replaces what was drawn.

The script is queued by Vaadin until the element is attached, so a component may get its data before it is shown
(e.g. in the constructor of a dialog).

## TreantTree

`ui/components/TreantTree.java`, `frontend/treant-connector.js`. npm packages `treant-js` and `raphael`, Treant's CSS
is imported with `@CssImport`.

`setTreeConfig(json)` takes a Treant configuration with one change: instead of the nested `nodeStructure`, `nodes` is a
**flat list**, and the connector builds the tree:

```json
{
  "chart": {"connectors": {"type": "step"}, "node": {"collapsable": false}},
  "nodes": [
    {"id": "1", "innerHTML": "<b>root</b>", "HTMLclass": "tree-node", "HTMLid": "1", "data": {"nodeId": "1"}},
    {"id": "2", "parentId": "1", "innerHTML": "child", "HTMLclass": "tree-node"}
  ]
}
```

| Node key | |
|---|---|
| `id` | Required, unique. |
| `parentId` | The parent's `id`. **The first node without a known parent is the root, any further one is dropped** - there is exactly one root, so a forest needs one component per tree. |
| `innerHTML` | The content of the node. It is HTML: escape anything the user typed. |
| `HTMLclass`, `HTMLid` | Class(es) and id of the node element. |
| `data` | Kept on the node. |

Events, as `addNodeClickListener` / `addNodeGotoListener`:

- `NodeClickEvent` - a node was clicked: `getNodeId()` (the `data-node-id` of the node or of an element in it, else the
  node's `HTMLid` without a `node-` prefix), `getNodeName()` and `getNodeTitle()` (text of `.node-name` and
  `.node-title` inside it).
- `NodeGotoEvent` - an element with `data-goto-id` inside a node was clicked (the node isn't clicked then):
  `getNodeId()` is that attribute.

The look is `.Treant` and `.Treant .node` in the platform's `platform-styles.css`, written with `!important` because Treant sets its own
inline styles. A tree is **only a tree**: a graph with cycles or nodes with several parents has to be cut into trees
and repeated nodes, which is why the graph below exists.

## ChartJs

`ui/widgets/ChartJs.java`, `frontend/chart-connector.js`. npm package `chart.js`.

`setChartConfig(json)` takes a Chart.js configuration (`type`, `data`, `options`) and draws it responsively into the
element (320px high, `chart-js` style in `platform-styles.css`; `setHeight` changes it). The connector takes the text and
grid colors from the Lumo variables of the page, so charts follow the theme: a switch between the light and the dark
theme redraws every chart on the page in the colors its element shows. A chart whose element has left the page is
destroyed (Chart.js keeps every chart until then); a `ChartJs` that is attached again is drawn by a new
`setChartConfig`.

## GraphView

`ui/widgets/GraphView.java`, `frontend/graph-connector.js`. npm package `cytoscape`. It draws what a tree can't:
nodes that are connected in a cycle or to several others.

`setGraph(json)`:

```json
{
  "nodes": [
    {"id": "a", "label": "Alice\nthe baker", "color": "#ffcc00", "textColor": "#000000"},
    {"id": "b", "label": "Bob", "color": "#102030", "textColor": "#ffffff", "image": "data:image/png;base64,..."}
  ],
  "edges": [
    {"id": "e1", "source": "a", "target": "b", "label": "employs\nsince spring", "bothWays": false}
  ],
  "centerId": "a"
}
```

| Key | |
|---|---|
| node `label` | May have several lines (`\n`). |
| node `color`, `textColor` | CSS colors of the background and the label. Colors end up in the drawing, so pass only validated values. |
| node `image` | Optional URL or data URI. The node is then a round picture with the label under it. |
| edge `source`, `target` | Node ids. An arrow points at the target. |
| edge `bothWays` | An arrow at both ends - a relationship that has no direction. |
| edge `label` | May have several lines. |
| `centerId` | The node the nodes are arranged around at first. |

The nodes are laid out in **rings** around the center (the `concentric` layout): the center in the middle, its
neighbours on the first ring, theirs on the second and so on, with the distance counted in edges, ignoring direction;
nodes the center can't reach are on the outermost ring. **A double click (or double tap) on a node arranges the graph
around that node**, animated, in the browser - there is no round trip to the server. The user can drag nodes and pan
and zoom the view. The component fills its parent (`graph-view` style, at least 300px high), so give the parent a
size, e.g. a `VerticalLayout` with `setSizeFull()` and `setFlexGrow(1, graph)` in a dialog; it follows later size
changes (a resizable dialog) with a `ResizeObserver`.

Theme colors of the lines and labels are read from the Lumo variables when the graph is drawn and passed through a
canvas, because the browser may compute a color to a form that Cytoscape can't parse. A theme change after that isn't
followed until the graph is drawn again.

## MarkdownEditor

`ui/widgets/MarkdownEditor.java`, `frontend/markdown-editor.tsx`. npm packages `@uiw/react-md-editor` (pinned, 4.1.2;
the `nohighlight` build, no syntax highlighter) and `rehype-sanitize`. Unlike the other three it is not a connector
called through `JavascriptLibrary` but a React web component: the Java class extends Vaadin's `ReactAdapterComponent`
(`@Tag("llmc-markdown-editor")`), the `.tsx` defines the element with a `ReactAdapterElement` whose `render` returns
the editor, and the two share **states** (`setState` / `addStateChangeListener` in Java, `hooks.useState` in the
script): `value`, `placeholder`, `readOnly` and `preview` (`edit`, `live`, `preview`; `setMode`, `getMode`). The mode buttons of the toolbar write `preview` back, so `addModeChangeListener` hears the mode the user picked. `localize(loc)` sends the tooltips of the toolbar in the page's language (state `labels`, a map by command name: `bold`, `heading1`..., `edit` / `live` / `preview`); the browser keeps the shortcut of a command after the text.

- **The text is sent on a pause.** The script keeps what is typed in a React state and writes the `value` state
  `SEND_DELAY_MS` (700 ms) after the last key, on blur and when the editor goes away, so a listener can save on every
  change. A `value` set by the server replaces the text unless it is the echo of what was sent. The Java listener of the
  state also hears the server's own `setState`; `MarkdownEditor` ignores a value equal to the one it has, so
  `addValueChangeListener` hears only the user. In a test, a change of the user is
  `editor.getElement().setPropertyJson("value", ...)`.
- **The toolbar is ours** (`commands`, `extraCommands`): bold, italic, strikethrough, line, headings (without their
  Ctrl/Cmd+1..6 shortcuts, the browser's tab switching), quote, code, code block, table, the three lists, and the three
  modes. Left out: link, image (it only types `![image](url)`), comment (an HTML comment would reach a model), help and
  full screen (Ctrl+0). A command's shortcut is its `shortcuts` field, the editor builds the key map from the commands it
  gets; matching is loose (Ctrl+Shift+B is bold too), Ctrl+Enter is not taken. `defaultTabEnable`: Tab moves the focus.
- **The preview is sanitized** (`rehype-sanitize`): HTML in the text shows as text, `{{macros}}` stay as typed.
- **A line break is a line break.** The preview shows every line of the text on a line of its own (`keepLineBreaks`, a small remark
  plugin of the script), without the two spaces at the end that Markdown asks for. The text itself is not changed.
- **Styling.** The editor renders into the light DOM, so the rules of `markdown-editor` in `platform-styles.css` reach it:
  it fills its height and its variables (`--md-editor-*`, `--color-*`) are Lumo's, which follow the color scheme by
  themselves; the script also sets `data-color-mode` from the `theme` attribute of `<html>` (a `MutationObserver`).
- **Images.** `setImageUploader(uploader)` sets the state `images`: the toolbar gets an image button (a hidden file input),
  and pasting or dropping image files into the textarea sends each to the `@ClientCallable` `uploadImage(fileName,
  base64)`, whose answer (the Markdown the uploader returns) goes in at the cursor; a failure calls `setOnUploadFailed`.
  `setImageSource(uuid -> AbstractStreamResource)` resolves the images whose address is `resource:<uuid>`: the server
  registers a stream per uuid in the session's resource registry (unregistered on detach) and sends the addresses as the
  state `imageUrls`; the preview's sanitize schema lets the `resource` protocol through for `src` and its `urlTransform`
  puts the address in.
- **Link clicks.** Ctrl/Cmd+click in the textarea or in the preview calls the `@ClientCallable` `linkClicked(typed, text,
  position, newTab)` through the element's `$server`: in the textarea `text` is the whole value and `position` the caret,
  in the preview the clicked text node and the offset in it (`caretPositionFromPoint` / `caretRangeFromPoint`), `newTab` is
  Shift. The text typed but not sent yet goes along as `typed` and is taken as the user's change first, so a listener
  that saves has it before the link opens. `addLinkClickListener` hears a `LinkClick(text, position, newTab)`; what is a
  link there is the listener's business.

## Adding a component for another library

1. Add the Java class (a `Div`) with `@NpmPackage(value = "<package>", version = "^x.y.z")` and
   `@JsModule("./<name>-connector.js")`. The Maven build downloads the package with the rest of the frontend; the first
   build after adding one is slow.
2. Write `src/main/resources/META-INF/frontend/<name>-connector.js` (a component only one application uses lives in
   that application's `src/main/frontend`): import the library, export `render<Name>(element, config)` that
   destroys what it drew into `element` before, and set `window.render<Name> = render<Name>`. Take colors from the Lumo
   variables rather than hard-coding them.
3. Add the static method to `JavascriptLibrary` (`element.executeJs("if (window.render<Name>) { window.render<Name>($0, JSON.parse($1)); }", element, json)`).
4. If the element needs a size or a positioning context, add the rule to `platform-styles.css` and its name to `CssStyles`
   (both with the same name; `StylesheetLayersTest` checks it).
5. Mark the class `@Extendable` and give each public method `@PublicAPI`, run
   `mvn clean test -Dtest=PublicAPISignatureTest` and paste what it prints ([Extendable hooks](extensions/extendable.md)).
6. Note it here and in the changelog.

## Components in plugins

A plugin can create `TreantTree`, `ChartJs`, `GraphView` and `MarkdownEditor` like any other Vaadin component: they are
classes of the library, and their scripts come with the application's frontend bundle. What a plugin **can't** do is add an npm
package or a JavaScript module to that bundle - it is built with the application. Libraries for plugins therefore have
to be added here, as a component. The only frontend resource a plugin can add is CSS (`ExtensionHasCss`, see [Extensions](extensions/index.md)); plugins run their own small scripts with `executeJs`.

## Vaadin add-ons

Besides the libraries above, the library uses two Vaadin add-ons (Maven dependencies, no npm):

| Add-on | Used for |
|---|---|
| [Viritin](https://github.com/viritin/viritin) (`in.virit:viritin`) | `VTabSheet`, a tab sheet. (A side bar that extensions add tabs to is the `TabDock` widget.) |
| [Font Awesome iron iconset](https://github.com/FlowingCode/FontAwesomeIronIconset) (`com.flowingcode.addons`) | The `FontAwesome.Solid` icons (`Solid.PLUS.create()`) used for buttons. |
