// Everything here enhances static pages. No server is needed for local previews.
const menu = document.querySelector(".menu");
const search = document.querySelector(".search");
const aside = document.querySelector("aside");

function disclosure(button) {
  button.hidden = false;
  const set = expanded => button.setAttribute("aria-expanded", String(expanded));
  button.addEventListener("click", () => set(button.getAttribute("aria-expanded") !== "true"));
  const nav = document.getElementById(button.getAttribute("aria-controls"));
  nav.addEventListener("click", () => set(false));
  button.closest("header, aside").addEventListener("keydown", event => {
    if (event.key === "Escape" && button.getAttribute("aria-expanded") === "true") {
      set(false);
      button.focus();
    }
  });
}
disclosure(menu);

if (aside) {
  const nav = aside.querySelector("nav");
  nav.id = "contents";
  const toggle = document.createElement("button");
  toggle.className = "toc-toggle";
  toggle.setAttribute("aria-controls", nav.id);
  toggle.setAttribute("aria-expanded", "false");
  toggle.textContent = "On this page";
  aside.prepend(toggle);
  disclosure(toggle);

  const sections = [...nav.querySelectorAll("a")].map(link => [link, document.querySelector(link.hash)]);
  function setCurrent() {
    const last = window.scrollY + innerHeight >= document.documentElement.scrollHeight - 1;
    const current = sections.filter(([, section]) => last || section.getBoundingClientRect().top <= 190).at(-1);
    for (const item of sections) {
      if (item === current) item[0].setAttribute("aria-current", "location");
      else item[0].removeAttribute("aria-current");
    }
  }
  setCurrent();
  window.addEventListener("scroll", setCurrent, { passive: true });
}

function setupTabs(editor) {
  const list = editor.querySelector(".tabs");
  const panels = [...editor.querySelectorAll("figure")];
  list.hidden = false;
  list.setAttribute("role", "tablist");
  const tabs = panels.map((panel, i) => {
    const button = document.createElement("button");
    const caption = panel.querySelector("figcaption");
    button.textContent = caption.textContent;
    caption.hidden = true;
    button.id = "tab-" + i;
    panel.id = "example-" + i;
    panel.setAttribute("role", "tabpanel");
    panel.setAttribute("aria-labelledby", button.id);
    button.setAttribute("role", "tab");
    button.setAttribute("aria-controls", panel.id);
    button.addEventListener("click", () => select(i));
    button.addEventListener("keydown", event => {
      const next = { ArrowLeft: i - 1, ArrowRight: i + 1, Home: 0, End: panels.length - 1 }[event.key];
      if (next === undefined) return;
      event.preventDefault();
      const index = (next + panels.length) % panels.length;
      select(index);
      tabs[index].focus();
    });
    list.append(button);
    return button;
  });
  function select(index) {
    tabs.forEach((tab, i) => {
      tab.setAttribute("aria-selected", String(index === i));
      tab.tabIndex = index === i ? 0 : -1;
      panels[i].hidden = index !== i;
    });
  }
  select(Math.max(0, panels.findIndex(panel => panel.hasAttribute("data-initial"))));
}
document.querySelectorAll(".editor, .trace").forEach(setupTabs);

function highlightLine(text) {
  const token = /(?<note>\/\/.*)|(?<value>"[^"\n]*"|\b\d+\b)|(?<kw>@\w+|\b(?:as|by|class|crossinline|data|else|false|fun|get|if|import|inline|interface|is|noinline|null|override|reified|return|true|val|var|when)\b)|(?<type>\b[A-Z]\w*)|(?<fn>\b\w+(?=\(|\s?\{))/g;
  const line = document.createElement("span");
  line.className = "line";
  // Give wrapped lines a hanging indent on narrow screens.
  line.style.setProperty("--indent", (text.length - text.trimStart().length + 2) + "ch");
  let start = 0;
  for (const match of text.matchAll(token)) {
    line.append(text.slice(start, match.index));
    const span = document.createElement("span");
    span.className = Object.keys(match.groups).find(key => match.groups[key] !== undefined);
    span.textContent = match[0];
    line.append(span);
    start = match.index + match[0].length;
  }
  line.append(text.slice(start));
  return line;
}
document.querySelectorAll(".kotlin").forEach(code => {
  const lines = code.textContent.split("\n");
  code.replaceChildren();
  lines.forEach((line, i) => {
    if (i) code.append("\n");
    code.append(highlightLine(line));
  });
});

function copyButton(container) {
  const button = document.createElement("button");
  button.className = "copy";
  button.setAttribute("aria-label", "Copy code");
  button.innerHTML = '<span role="status"></span><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><rect x="8" y="8" width="13" height="13" rx="2"/><path d="M15 5V4a1 1 0 0 0-1-1H5a2 2 0 0 0-2 2v9a1 1 0 0 0 1 1h1"/></svg>';
  if (container.classList.contains("editor")) container.querySelector(".tabs").after(button);
  else container.querySelector("figcaption").append(button);
  const status = button.querySelector("span");
  let timer;
  button.addEventListener("click", async () => {
    const code = container.querySelector("figure:not([hidden]) code");
    try {
      await navigator.clipboard.writeText(code.textContent);
      status.textContent = "Copied";
    } catch {
      window.getSelection().selectAllChildren(code);
      status.textContent = "Selected";
    }
    clearTimeout(timer);
    timer = setTimeout(() => { status.textContent = ""; }, 1900);
  });
}
document.querySelectorAll(".editor, article .snippet").forEach(copyButton);

// Search titles, symbols and common questions without fetching other pages.
const catalog = {
  Guide: ["guide", [
    ["trees", "What is a Syzygy?", "composable scope astronomy three trees dimensions alignment lifetimes dependency graphs presentation UI regions rename"],
    ["three-trees", "Three trees diagram", "Syzygy alignment graph presentation UI AppScope SettingsScope RenameScope"],
    ["boundaries", "Where does a Syzygy begin?", "boundaries scope names and instances graph instance AppScope LoggedInScope FeatureScope DI nested child scopes search regions"],
    ["setup", "Choose a module", "setup installation gradle dependency android ios jvm desktop web WebAssembly wasmJs browser syzygy-projection Kotlin compose multiplatform"],
    ["alignment", "Create a Syzygy", "alignment counter presentCounter key create a graph createGraph factory remember recomposition presenter"],
    ["presentation", "Run the presenter", "appstate transform molecule composition state host"],
    ["rendering", "Render in a separate composition", "projection registry map host metro injection wiring"],
    ["compiler", "Contribute projections with Metro", "Syzygy Gradle plugin syzygy-projection commonMainImplementation ContributesProjection compiler extension context parameters injected dependencies sealed hierarchy polymorphic modifier lazy manual wiring"],
    ["ownership", "How the UI finds a renderer", "ownership exact equal shared singleton ambiguity siblings nested state class error"],
    ["transitions", "Animate a screen change", "projection transition exit active outgoing animation"],
    ["back", "Handle Back in the UI", "navigation back scope overlay modal android"],
    ["lifetime", "Graph lifetime and cleanup", "dispose retain shutdown close autocloseable suspendcloseablegraph cancellation effects strategy"],
    ["extensions", "Extending the alignment", "add dimensions extension extensibility tracing span TracedRegistry AlignmentStrategy ProjectionRegistry logging analytics"],
    ["testing", "Test a presenter", "counter CounterTest transformTest molecule moleculeFlow turbine test fake graph"],
  ]],
  "API reference": ["api", [
    ["syzygy", "syzygy", "composable scope createGraph key content Compose Hot Reload presenter recomposition returned Unit nullable state IllegalStateException"],
    ["alignment-strategy", "AlignmentStrategy", "align retainGraph extension hold"],
    ["contributes-projection", "@ContributesProjection", "Metro compiler plugin scope composable annotation context dependencies sealed state modifier"],
    ["projection", "Projection", "renderer project output modifier"],
    ["projection-registry", "ProjectionRegistry", "projections lazy map host alignmentstrategy"],
    ["projection-host", "ProjectionHost", "host.Project root modifier"],
    ["project", "Project", "child ui nested modifier"],
    ["projection-transition", "ProjectionTransition", "transform animation"],
    ["transition-factory", "projectionTransition", "lambda animation rule"],
    ["active", "LocalProjectionActive", "LocalProjectionActive.current exit animation"],
    ["back-host", "BackHost", "content canHandleBack dispatchBack"],
    ["android-back-host", "AndroidBackHost", "backhandler dispatcher"],
    ["back-scope", "BackScope", "handler onBackPress active navigation"],
    ["back-overlay", "BackOverlay", "order onBackPress modal active dialog"],
  ]],
  Sample: ["sample", [
    ["run", "Run the sample", "build jdk sdk gradle setup install emulator Android iOS simulator Xcode desktop JVM web WebAssembly wasmJs browser Compose Multiplatform Hot Reload hotRunDesktop"],
    ["root", "Connect the two compositions", "app graph host activity metro transform"],
    ["visits", "Navigate to Settings", "home profile timer entry stack navigation navigator"],
    ["rename", "Open the Rename dialog", "child graph state settings projection overlay"],
    ["dismiss", "Save or dismiss", "back events callbacks user name"],
    ["verify", "Verify the behavior", "tests build recreation android device"],
  ]],
};

const dialog = document.createElement("dialog");
dialog.setAttribute("aria-label", "Search documentation");
dialog.innerHTML = '<div class="search-field"><input type="search" placeholder="Search documentation…" aria-label="Search documentation" autofocus><button>Close</button></div><div class="results"></div>';
document.body.append(dialog);
const input = dialog.querySelector("input");
const results = dialog.querySelector(".results");
const entries = Object.entries(catalog).flatMap(([page, [file, items]]) =>
  items.map(([id, title, keywords]) => ({ page, title, keywords, href: file + ".html#" + id })));
const normalize = text => text.toLowerCase().replace(/[^a-z0-9]/g, "");
function renderResults() {
  const terms = input.value.trim().split(/\s+/).map(normalize);
  const matches = entries.filter(entry => {
    const words = normalize(entry.title + " " + entry.keywords + " " + entry.page);
    return terms.every(term => words.includes(term));
  });
  if (input.value.trim()) {
    const score = entry => entry.title === input.value.trim() ? 3 :
      normalize(entry.title) === normalize(input.value) ? 2 :
      Number(normalize(entry.title).includes(terms[0]));
    matches.sort((a, b) => score(b) - score(a));
  }
  results.replaceChildren();
  for (const { page, title, href } of matches) {
    const link = document.createElement("a");
    const group = document.createElement("small");
    link.href = href;
    group.textContent = page;
    link.append(title, group);
    link.addEventListener("click", () => dialog.close());
    results.append(link);
  }
  if (!matches.length) results.innerHTML = '<p role="status">No results. Try a symbol like Project or a topic like Back.</p>';
  else results.firstChild.className = "chosen";
  results.scrollTop = 0;
}
function openSearch() {
  menu.setAttribute("aria-expanded", "false");
  input.value = "";
  renderResults();
  dialog.showModal();
  input.focus();
}
input.addEventListener("input", renderResults);
dialog.querySelector("button").addEventListener("click", () => dialog.close());
dialog.addEventListener("click", event => {
  if (event.target === dialog) dialog.close();
});
input.addEventListener("keydown", event => {
  if (event.key === "Escape") {
    event.preventDefault();
    dialog.close();
    return;
  }
  const current = results.querySelector(".chosen");
  if (!current) return;
  if (event.key === "Enter") current.click();
  if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
  event.preventDefault();
  const next = event.key === "ArrowDown" ? current.nextElementSibling : current.previousElementSibling;
  if (next) {
    current.classList.remove("chosen");
    next.classList.add("chosen");
    next.scrollIntoView({ block: "nearest" });
  }
});
search.hidden = false;
if (/Mac|iPhone|iPad/.test(navigator.platform)) search.querySelector("kbd").textContent = "⌘ K";
search.addEventListener("click", openSearch);
document.addEventListener("keydown", event => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
    event.preventDefault();
    if (dialog.open) dialog.close();
    else openSearch();
  }
});
