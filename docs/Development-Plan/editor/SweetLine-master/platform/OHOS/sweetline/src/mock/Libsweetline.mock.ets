interface MockPalette {
  names: string[];
  styles: Int32Array;
  hasInlineStyles: boolean;
}

class MockDocument {
  private docUri: string;
  private text: string;

  constructor(uri: string = '', text: string = '') {
    this.docUri = uri;
    this.text = text;
  }

  uri(): string {
    return this.docUri;
  }

  lineCount(): number {
    if (this.text.length === 0) {
      return 0;
    }
    return this.text.split(/\r\n|\r|\n/).length;
  }

  setText(text: string): void {
    this.text = text;
  }

  getText(): string {
    return this.text;
  }

  lineText(line: number): string {
    if (this.text.length === 0 || line < 0) {
      return '';
    }
    const lines = this.text.split(/\r\n|\r|\n/);
    return line < lines.length ? lines[line] : '';
  }

  patch(startLine: number, startCol: number, endLine: number, endCol: number,
        newText: string, _columnUnit: number = 2): Int32Array {
    const lines = this.text.length === 0 ? [''] : this.text.split('\n');
    const clampedStartLine = Math.max(0, Math.min(startLine, lines.length - 1));
    const clampedEndLine = Math.max(clampedStartLine, Math.min(endLine, lines.length - 1));
    const prefix = lines[clampedStartLine].slice(0, Math.max(0, startCol));
    const suffix = lines[clampedEndLine].slice(Math.max(0, endCol));
    const insertedLines = (prefix + newText + suffix).split('\n');
    lines.splice(clampedStartLine, clampedEndLine - clampedStartLine + 1, ...insertedLines);
    this.text = lines.join('\n');
    const newEndLine = clampedStartLine + insertedLines.length - 1;
    return new Int32Array([clampedStartLine, clampedEndLine, newEndLine]);
  }

  close(): void {
    this.text = '';
  }
}

class MockAnalyzer {
  private hlFrontier: number = 0;
  private stFrontier: number = 0;

  applyEdits(edits: Int32Array | Array<Object>, _localBudget?: Object): Int32Array {
    let dirtyStart = 0;
    let dirtyCount = 0;
    if (edits instanceof Int32Array && edits.length >= 3) {
      dirtyStart = edits[0];
      dirtyCount = Math.max(1, edits[2] - edits[0] + 1);
    }
    return new Int32Array([1, dirtyStart, dirtyCount, this.hlFrontier]);
  }

  advanceHighlight(targetLine: number, _budget?: Object): Int32Array {
    const targetFrontier = Math.max(this.hlFrontier, targetLine + 1);
    const processed = Math.max(0, targetFrontier - this.hlFrontier);
    this.hlFrontier = targetFrontier;
    return new Int32Array([0, this.hlFrontier, processed, 0, 0, 0]);
  }

  advanceStructure(targetLine: number, _budget?: Object): Int32Array {
    const targetFrontier = Math.max(this.stFrontier, targetLine + 1);
    const processed = Math.max(0, targetFrontier - this.stFrontier);
    this.stFrontier = targetFrontier;
    return new Int32Array([0, this.stFrontier, processed, 0, 0, 0]);
  }

  queryHighlight(startLine: number, lineCount: number, columnUnit: number = 2,
                 mode: number = 1, _budget?: Object): Int32Array {
    const count = Math.max(0, lineCount);
    const buf = new Int32Array(8 + count * 4);
    buf[0] = startLine;
    buf[1] = startLine + count;
    buf[2] = this.hlFrontier;
    buf[3] = columnUnit;
    buf[4] = 0;
    buf[5] = mode === 1 ? 1 : 0;
    buf[6] = count;
    buf[7] = 0;
    return buf;
  }

  queryIndentGuides(startLine: number, lineCount: number, _budget?: Object): Int32Array {
    const count = Math.max(0, lineCount);
    const buf = new Int32Array(4 + count * 4);
    buf[0] = 0;
    buf[1] = count;
    buf[2] = startLine;
    buf[3] = startLine + count;
    for (let i = 0; i < count; i++) {
      const base = 4 + i * 4;
      buf[base] = 0;
      buf[base + 1] = 2;
      buf[base + 2] = 0;
      buf[base + 3] = 0;
    }
    return buf;
  }

  queryBracketPairs(startLine: number, lineCount: number, _columnUnit: number = 2, _budget?: Object): Int32Array {
    const count = Math.max(0, lineCount);
    const buf = new Int32Array(4 + count);
    buf[0] = startLine;
    buf[1] = startLine + count;
    buf[2] = count;
    buf[3] = 8;
    return buf;
  }

  findMatchingBracket(_line: number, _col: number, _columnUnit: number = 2, _budget?: Object): Int32Array | null {
    return null;
  }

  highlightFrontier(): number {
    return this.hlFrontier;
  }

  structureFrontier(): number {
    return this.stFrontier;
  }

  close(): void {}
}

class MockDocumentAnalyzer {
  private doc: MockDocument;
  private coreAnalyzer: MockAnalyzer;

  constructor(doc: MockDocument) {
    this.doc = doc;
    this.coreAnalyzer = new MockAnalyzer();
  }

  analyze(columnUnit: number = 2): Int32Array {
    return this.coreAnalyzer.queryHighlight(0, this.doc.lineCount(), columnUnit, 0);
  }

  analyzeRange(startLine: number, lineCount: number, columnUnit: number = 2, mode: number = 0): Int32Array {
    return this.coreAnalyzer.queryHighlight(startLine, lineCount, columnUnit, mode);
  }

  patchAndAnalyze(startLine: number, startCol: number, endLine: number, endCol: number,
                  newText: string, columnUnit: number = 2): Int32Array {
    this.doc.patch(startLine, startCol, endLine, endCol, newText, columnUnit);
    return this.analyze(columnUnit);
  }

  patchAndAnalyzeRange(startLine: number, startCol: number, endLine: number, endCol: number, newText: string,
                       visibleStartLine: number, visibleLineCount: number, columnUnit: number = 2): Int32Array {
    this.doc.patch(startLine, startCol, endLine, endCol, newText, columnUnit);
    return this.analyzeRange(visibleStartLine, visibleLineCount, columnUnit, 0);
  }

  analyzeIndentGuides(): Int32Array {
    return this.coreAnalyzer.queryIndentGuides(0, this.doc.lineCount());
  }

  analyzeIndentGuidesRange(startLine: number, lineCount: number): Int32Array {
    return this.coreAnalyzer.queryIndentGuides(startLine, lineCount);
  }

  analyzeBracketPairs(columnUnit: number = 2): Int32Array {
    return this.coreAnalyzer.queryBracketPairs(0, this.doc.lineCount(), columnUnit);
  }

  analyzeBracketPairsRange(startLine: number, lineCount: number, columnUnit: number = 2, _budget?: Object): Int32Array {
    return this.coreAnalyzer.queryBracketPairs(startLine, lineCount, columnUnit);
  }

  findMatchingBracket(line: number, col: number, columnUnit: number = 2): Int32Array | null {
    return this.coreAnalyzer.findMatchingBracket(line, col, columnUnit);
  }

  document(): MockDocument | null {
    return this.doc;
  }

  core(): MockAnalyzer | null {
    return this.coreAnalyzer;
  }

  close(): void {}
}

class MockEngine {
  private macros: Set<string> = new Set<string>();
  private styles: Map<number, string> = new Map<number, string>();
  private syntaxes: Map<string, MockPalette> = new Map<string, MockPalette>();

  defineMacro(name: string): void {
    this.macros.add(name);
  }

  undefineMacro(name: string): void {
    this.macros.delete(name);
  }

  isMacroDefined(name: string): boolean {
    return this.macros.has(name);
  }

  registerStyle(name: string, styleId: number): void {
    this.styles.set(styleId, name);
  }

  styleName(styleId: number): string {
    return this.styles.get(styleId) ?? 'default';
  }

  compileJson(json: string, inlineStyle: boolean = false): string {
    const nameMatch = /"name"\s*:\s*"([^"]+)"/.exec(json);
    const name = nameMatch !== null ? nameMatch[1] : 'mock';
    this.syntaxes.set(name, {
      names: ['default'],
      styles: new Int32Array(inlineStyle ? 3 : 0),
      hasInlineStyles: inlineStyle
    });
    return name;
  }

  compileFile(_path: string, inlineStyle: boolean = false): string {
    this.syntaxes.set('mock', {
      names: ['default'],
      styles: new Int32Array(inlineStyle ? 3 : 0),
      hasInlineStyles: inlineStyle
    });
    return 'mock';
  }

  getPalette(syntaxName: string): MockPalette | null {
    return this.syntaxes.get(syntaxName) ?? null;
  }

  highlightText(_syntaxOrFile: string, text: string, columnUnit: number = 2): Int32Array {
    const lineCount = text.length === 0 ? 0 : text.split(/\r\n|\r|\n/).length;
    const buf = new Int32Array(8 + lineCount * 4);
    buf[0] = 0;
    buf[1] = lineCount;
    buf[2] = lineCount;
    buf[3] = columnUnit;
    buf[4] = 0;
    buf[5] = 0;
    buf[6] = lineCount;
    buf[7] = 0;
    return buf;
  }

  analyzeLine(_syntaxOrFile: string, _lineText: string, startState: number = 0, _columnUnit: number = 2): Int32Array {
    return new Int32Array([startState, 0, 0]);
  }

  analyzeIndentGuides(_syntaxOrFile: string, text: string, _tabSize: number = 4): Int32Array {
    const lineCount = text.length === 0 ? 0 : text.split(/\r\n|\r|\n/).length;
    const buf = new Int32Array(4 + lineCount * 4);
    buf[0] = 0;
    buf[1] = lineCount;
    buf[2] = 0;
    buf[3] = lineCount;
    return buf;
  }

  analyzeBracketPairs(_syntaxOrFile: string, text: string, _columnUnit: number = 2): Int32Array {
    const lineCount = text.length === 0 ? 0 : text.split(/\r\n|\r|\n/).length;
    const buf = new Int32Array(4 + lineCount);
    buf[0] = 0;
    buf[1] = lineCount;
    buf[2] = lineCount;
    buf[3] = 8;
    return buf;
  }

  createAnalyzer(_fileName: string, _lineSource: Object, _config?: Object): MockAnalyzer | null {
    return new MockAnalyzer();
  }

  createAnalyzerBySyntax(_syntaxName: string, _lineSource: Object, _config?: Object): MockAnalyzer | null {
    return new MockAnalyzer();
  }

  createDocumentAnalyzer(doc: MockDocument, _syntaxOrFile?: string | null,
                         _config?: Object): MockDocumentAnalyzer | null {
    return new MockDocumentAnalyzer(doc);
  }

  close(): void {
    this.macros.clear();
    this.styles.clear();
    this.syntaxes.clear();
  }
}

const NativeMock: Record<string, Object> = {
  'Document': MockDocument,
  'Engine': MockEngine,
  'Analyzer': MockAnalyzer,
  'DocumentAnalyzer': MockDocumentAnalyzer,
};

export default NativeMock;
