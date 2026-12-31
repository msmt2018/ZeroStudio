declare namespace sweetlineNative {
  /**
   * Raw style palette returned by Engine.getPalette().
   * styles packs 3 int32 values per entry: [foreground, background, flags].
   */
  export interface NativeStylePalette {
    names: string[];
    styles: Int32Array;
    hasInlineStyles: boolean;
  }

  /**
   * Native chunked UTF-8 document backed by C++ sweetline::Document.
   */
  export class Document {
    constructor(uri?: string, text?: string);
    uri(): string;
    lineCount(): number;
    setText(text: string): void;
    getText(): string;
    lineText(line: number): string;
    patch(startLine: number, startCol: number, endLine: number, endCol: number, newText: string, columnUnit?: number): Int32Array;
    close(): void;
  }

  /**
   * Native incremental document analyzer backed by C++ sweetline::Analyzer.
   */
  export class Analyzer {
    applyEdits(edits: Int32Array | Array<Object>, localBudget?: Object): Int32Array;
    advanceHighlight(targetLine: number, budget?: Object): Int32Array;
    advanceStructure(targetLine: number, budget?: Object): Int32Array;
    queryHighlight(startLine: number, lineCount: number, columnUnit?: number, mode?: number, budget?: Object): Int32Array;
    queryIndentGuides(startLine: number, lineCount: number, budget?: Object): Int32Array;
    queryBracketPairs(startLine: number, lineCount: number, columnUnit?: number, budget?: Object): Int32Array;
    findMatchingBracket(line: number, col: number, columnUnit?: number, budget?: Object): Int32Array | null;
    highlightFrontier(): number;
    structureFrontier(): number;
    close(): void;
  }

  /**
   * Native synchronous facade combining a Document and an incremental Analyzer.
   */
  export class DocumentAnalyzer {
    analyze(columnUnit?: number): Int32Array;
    analyzeRange(startLine: number, lineCount: number, columnUnit?: number, mode?: number): Int32Array;
    patchAndAnalyze(startLine: number, startCol: number, endLine: number, endCol: number, newText: string, columnUnit?: number): Int32Array;
    patchAndAnalyzeRange(startLine: number, startCol: number, endLine: number, endCol: number, newText: string, visibleStartLine: number, visibleLineCount: number, columnUnit?: number): Int32Array;
    analyzeIndentGuides(): Int32Array;
    analyzeIndentGuidesRange(startLine: number, lineCount: number): Int32Array;
    analyzeBracketPairs(columnUnit?: number): Int32Array;
    analyzeBracketPairsRange(startLine: number, lineCount: number, columnUnit?: number, budget?: Object): Int32Array;
    findMatchingBracket(line: number, col: number, columnUnit?: number): Int32Array | null;
    document(): Document | null;
    core(): Analyzer | null;
    close(): void;
  }

  /**
   * Native grammar compiler, style registry, analyzer factory, and one-shot helper engine.
   */
  export class Engine {
    constructor();
    defineMacro(name: string): void;
    undefineMacro(name: string): void;
    isMacroDefined(name: string): boolean;
    registerStyle(name: string, styleId: number): void;
    styleName(styleId: number): string;
    compileJson(json: string, inlineStyle?: boolean): string;
    compileFile(path: string, inlineStyle?: boolean): string;
    getPalette(syntaxName: string): NativeStylePalette | null;
    highlightText(syntaxOrFile: string, text: string, columnUnit?: number): Int32Array;
    analyzeLine(syntaxOrFile: string, lineText: string, startState?: number, columnUnit?: number): Int32Array;
    analyzeIndentGuides(syntaxOrFile: string, text: string, tabSize?: number): Int32Array;
    analyzeBracketPairs(syntaxOrFile: string, text: string, columnUnit?: number): Int32Array;
    createAnalyzer(fileName: string, lineSource: Object, config?: Object): Analyzer | null;
    createAnalyzerBySyntax(syntaxName: string, lineSource: Object, config?: Object): Analyzer | null;
    createDocumentAnalyzer(doc: Document, syntaxOrFile?: string | null, config?: Object): DocumentAnalyzer | null;
    close(): void;
  }
}

export default sweetlineNative;
