# SweetLine for WebAssembly

SweetLine for WebAssembly exposes the SweetLine native engine through Emscripten Embind with idiomatic JavaScript APIs, UTF-16 column offsets by default, and fast flat `Int32Array` / zero-copy `Uint32Array` token buffers.

## Build Output

- `sweetline.js` (ES6 module exporting `createSweetLine`)
- `sweetline.wasm`

Prebuilt artifacts are placed under `prebuilt/wasm`.

## Quick Start (One-Shot Highlighting)

All column coordinates default to `ColumnUnit.UTF16_CODE_UNITS`, matching JavaScript string indices (`String.prototype.slice`).

```javascript
import createSweetLine from './sweetline.js';

const sl = await createSweetLine();
const engine = new sl.Engine();

try {
  engine.registerStyle('keyword', 1);
  engine.registerStyle('string', 2);
  engine.registerStyle('comment', 4);
  engine.compileJson(syntaxJson);

  const result = engine.highlightText('main.js', sourceCode);
  try {
    // Fast flat Int32Array access (4 ints per line/token, zero per-token JS allocations)
    const lineEntries = result.lineEntriesInt32(); // [tokenOffset, tokenCount, endState, flags]
    const flatTokens = result.tokensInt32();       // [start, length, styleId, flags]

    // Or convenient JS objects per line
    const line0Tokens = result.tokensOfLine(0);
    console.log('Total spans:', result.spanCount(), 'Line 0:', line0Tokens);
  } finally {
    result.delete();
  }
} catch (err) {
  if (err.name === 'SyntaxCompileError') {
    console.error(`Syntax error [${err.errorCode}]: ${err.message}`);
  }
  throw err;
} finally {
  engine.delete();
}
```

## Document & Incremental Analysis (`DocumentAnalyzer`)

Use `Document` + `DocumentAnalyzer` for synchronous in-memory incremental highlighting, indent guides, bracket pairs, and matching-bracket lookup:

```javascript
const doc = new sl.Document('file:///Main.java', sourceCode);
const analyzer = engine.createDocumentAnalyzer(doc, { tabSize: 4 });

try {
  // Initial full analysis
  const initial = analyzer.analyze();
  initial.delete();

  // Viewport-only incremental edit + highlight
  const visible = { startLine: 0, lineCount: 80 };
  const slice = analyzer.patchAndAnalyzeRange(
    { start: { line: 0, column: 0 }, end: { line: 0, column: 0 } },
    '// header\n',
    visible
  );
  try {
    console.log('Visible lines:', slice.lineCount(), 'Spans:', slice.spanCount());
  } finally {
    slice.delete();
  }

  // Structural queries (return plain JS objects; no delete() required)
  const guides = analyzer.analyzeIndentGuidesRange(visible);
  const brackets = analyzer.analyzeBracketPairsRange(visible);
  const match = analyzer.findMatchingBracket(1, 20);
  if (match.matched) {
    console.log('Partner bracket:', match.partnerRange);
  }
} finally {
  analyzer.delete();
  doc.delete();
}
```

## Custom External Line Buffer (`Analyzer` + JS `LineSource`)

Editors that maintain their own text buffer (e.g. PieceTree or array of lines) can bind directly to the core incremental `Analyzer` without duplicating text into a `Document`, and reuse a single `HighlightResult` across frames:

```javascript
const lines = ['function add(a, b) {', '  return a + b;', '}'];
const lineSource = {
  lineCount: () => lines.length,
  readLine: (line) => (line < lines.length ? lines[line] : null),
};

const analyzer = engine.createAnalyzer('app.js', lineSource, { tabSize: 2 });
const frameBuffer = new sl.HighlightResult();

try {
  // Reusable viewport query (zero C++ vector reallocation across frames)
  analyzer.queryHighlightInto(0, lines.length, frameBuffer, {
    columnUnit: sl.ColumnUnit.UTF16_CODE_UNITS,
    mode: sl.HighlightMode.EXACT,
  });

  // Zero-copy Uint32Array view over WASM memory: [start, length, styleId | (flags << 16)]
  // Valid until frameBuffer is mutated/deleted or WASM memory grows.
  const raw = frameBuffer.rawTokensView();
  console.log('Raw uint32 count:', raw.length);

  // Notify analyzer after mutating host storage
  lines[1] = '  return (a + b) * 2;';
  const editRes = analyzer.applyEdit({ startLine: 1, oldEndLine: 1, newEndLine: 1 });
  console.log('Converged:', editRes.converged);
} finally {
  frameBuffer.delete();
  analyzer.delete();
}
```

## Resource Management

Only the five native-backed Embind classes require deterministic `delete()` calls:

- `Engine`
- `Document`
- `Analyzer`
- `DocumentAnalyzer`
- `HighlightResult`

All other structs and query results (`Position`, `Range`, `LineRange`, `LineEdit`, `Budget`, `AnalyzerConfig`, `Style`, `StylePalette`, `Token`, `LineEntry`, `EditResult`, `AdvanceResult`, `IndentGuideResult`, `BracketResult`, `BracketMatch`, `LineAnalyzeResult`, `SyntaxInfo`) are plain JavaScript objects garbage-collected automatically.

## Build

Using CMake directly with Emscripten and Ninja:

```bash
emcmake cmake -S . -B build/emscripten -G Ninja \
  -DCMAKE_BUILD_TYPE=Release \
  -DSWEETLINE_BUILD_WASM_EMBIND=ON \
  -DSWEETLINE_BUILD_SHARED=OFF \
  -DSWEETLINE_BUILD_STATIC=OFF \
  -DSWEETLINE_BUILD_TESTS=OFF
cmake --build build/emscripten
```

Or using the repository build script:

```bash
./scripts/build-shared.sh --platform wasm
```

See [CHANGELOG.md](CHANGELOG.md) for release notes.
