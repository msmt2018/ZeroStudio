import { sweetline } from '@qiplat/sweetline';
import { ResourceUtils } from './ResourceUtils';
import { HighlightTheme } from './HighlightTheme';

const TAG = 'SampleHighlight';
const SYNTAX_RAWFILE_DIR = 'syntaxes';
const EXAMPLE_RAWFILE_DIR = 'examples';
const SYNTAX_SAMPLE_FILE = 'json-sweetline.json';

interface SpanItem {
  text: string;
  color: number;
}

interface BracketRenderToken {
  start: number;
  end: number;
  color: number;
}

const EXCLUDED_COMMON_SYNTAX_FILES: string[] = [
  'yaml(non zero width).json',
];

function isCommonSyntaxFile(fileName: string): boolean {
  return fileName.endsWith('.json')
    && !fileName.endsWith('-inlineStyle.json')
    && !EXCLUDED_COMMON_SYNTAX_FILES.includes(fileName);
}

function rawfilePath(directory: string, fileName: string): string {
  return `${directory}/${fileName}`;
}

@Entry
@Component
struct Index {
  private commonEngine: sweetline.Engine = new sweetline.Engine();
  private documentAnalyzer: sweetline.DocumentAnalyzer | null = null;
  private readonly bracketPalette: number[] = [
    0xFF7DD3FC,
    0xFFF9A8D4,
    0xFFFDE047,
    0xFF86EFAC,
    0xFFC4B5FD,
    0xFFFDBA74,
  ];
  private themes: HighlightTheme[] = HighlightTheme.builtinThemes();
  private hasPreparedSyntaxes: boolean = false;
  private isPreparingSyntaxes: boolean = false;
  private syntaxWarmupSummary: string = '';
  @State currentThemeIndex: number = 0;
  @State currentTheme: HighlightTheme = HighlightTheme.sweetLineDark();
  @State exampleFiles: string[] = [];
  @State selectedFileIndex: number = 0;
  @State highlightSpans: SpanItem[] = [];
  @State analyzeTime: string = '';
  private renderVersion: number = 0;

  aboutToAppear(): void {
    if (this.hasPreparedSyntaxes || this.isPreparingSyntaxes) {
      return;
    }
    this.registerStyles(this.commonEngine);
    this.commonEngine.defineMacro('OHOS');
    this.isPreparingSyntaxes = true;
    this.analyzeTime = 'Compiling demo syntaxes...';
    void this.prepareDemoSyntaxes();
  }

  aboutToDisappear(): void {
    if (this.documentAnalyzer !== null) {
      this.documentAnalyzer.close();
      this.documentAnalyzer = null;
    }
    this.commonEngine.close();
  }

  build() {
    Column() {
      Row() {
        Text(this.currentTheme.name)
          .fontSize(12)
          .fontColor(this.argbToColor(this.currentTheme.textColor))
          .padding({ left: 8, right: 8 })
          .layoutWeight(1)
          .onClick(() => {
            this.showThemeDialog();
          })

        Select(this.exampleFiles.map((file: string) => {
          return { value: file } as SelectOption;
        }))
          .selected(this.selectedFileIndex)
          .value(this.exampleFiles.length > 0 ? this.exampleFiles[this.selectedFileIndex] : '')
          .font({ size: 12 })
          .fontColor(this.argbToColor(this.currentTheme.textColor))
          .selectedOptionFont({ size: 12 })
          .optionFont({ size: 12 })
          .constraintSize({ maxWidth: 200 })
          .onSelect((index: number) => {
            this.selectedFileIndex = index;
            this.highlightFile(this.exampleFiles[index]);
          })
      }
      .width('100%')
      .height(48)
      .padding({ left: 8, right: 8 })
      .justifyContent(FlexAlign.SpaceBetween)

      Scroll() {
        Text() {
          ForEach(this.highlightSpans, (item: SpanItem) => {
            Span(item.text)
              .fontColor(this.argbToColor(item.color))
              .fontSize(12)
              .fontFamily('monospace')
          }, (_item: SpanItem, index: number) => `${this.renderVersion}_${index}`)
        }
        .width('100%')
        .padding(8)
      }
      .layoutWeight(1)
      .width('100%')
      .scrollBar(BarState.Auto)
      .edgeEffect(EdgeEffect.Spring)

      Row() {
        Text(this.analyzeTime)
          .fontSize(11)
          .fontColor(this.argbToColor(this.currentTheme.textColor))
          .opacity(0.7)
      }
      .width('100%')
      .height(32)
      .padding({ left: 8, right: 8 })
      .justifyContent(FlexAlign.End)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.argbToColor(this.currentTheme.backgroundColor))
  }

  /**
   * Show theme selection action sheet.
   */
  private showThemeDialog(): void {
    const sheets: Array<SheetInfo> = this.themes.map((theme: HighlightTheme, index: number) => {
      const info: SheetInfo = {
        title: theme.name,
        action: () => {
          this.currentThemeIndex = index;
          this.currentTheme = this.themes[index];
          this.reHighlightCurrentFile();
        }
      };
      return info;
    });
    ActionSheet.show({
      title: 'Select Highlight Theme',
      message: '',
      sheets: sheets,
      cancel: () => {
      }
    });
  }

  private registerStyles(engine: sweetline.Engine): void {
    engine.registerStyle('keyword', HighlightTheme.STYLE_KEYWORD);
    engine.registerStyle('string', HighlightTheme.STYLE_STRING);
    engine.registerStyle('number', HighlightTheme.STYLE_NUMBER);
    engine.registerStyle('comment', HighlightTheme.STYLE_COMMENT);
    engine.registerStyle('class', HighlightTheme.STYLE_CLASS);
    engine.registerStyle('method', HighlightTheme.STYLE_METHOD);
    engine.registerStyle('variable', HighlightTheme.STYLE_VARIABLE);
    engine.registerStyle('punctuation', HighlightTheme.STYLE_PUNCTUATION);
    engine.registerStyle('annotation', HighlightTheme.STYLE_ANNOTATION);
    engine.registerStyle('preprocessor', HighlightTheme.STYLE_PREPROCESSOR);
    engine.registerStyle('macro', HighlightTheme.STYLE_MACRO);
    engine.registerStyle('lifetime', HighlightTheme.STYLE_LIFETIME);
    engine.registerStyle('selector', HighlightTheme.STYLE_SELECTOR);
    engine.registerStyle('builtin', HighlightTheme.STYLE_BUILTIN);
    engine.registerStyle('url', HighlightTheme.STYLE_URL);
    engine.registerStyle('property', HighlightTheme.STYLE_PROPERTY);
  }

  private async prepareDemoSyntaxes(): Promise<void> {
    try {
      const context = this.getUIContext().getHostContext();
      if (context === undefined) {
        this.analyzeTime = 'Failed to access demo resources';
        return;
      }
      const syntaxFileList = ResourceUtils.listRawFileNames(context, SYNTAX_RAWFILE_DIR);
      const syntaxFiles: string[] = [];
      for (const fileName of syntaxFileList) {
        if (isCommonSyntaxFile(fileName)) {
          syntaxFiles.push(fileName);
        }
      }
      syntaxFiles.sort();

      const startedAt = Date.now();
      const compiledCount = await this.precompileCommonSyntaxes(context, syntaxFiles);
      const elapsed = Date.now() - startedAt;
      this.syntaxWarmupSummary = `Compiled ${compiledCount} syntax rule files in ${elapsed}ms`;
      this.analyzeTime = this.syntaxWarmupSummary;
      this.hasPreparedSyntaxes = true;
      this.loadExampleFiles(undefined, syntaxFileList);
    } catch (error) {
      const detail = this.describeError(error);
      this.analyzeTime = `Failed to compile demo syntaxes: ${detail}`;
      console.error(TAG, `Failed to precompile demo syntaxes: ${detail}`);
    } finally {
      this.isPreparingSyntaxes = false;
    }
  }

  private async precompileCommonSyntaxes(context: Context | undefined, syntaxFiles: string[]): Promise<number> {
    const syntaxJsonMap: Map<string, string> = new Map();
    for (const syntaxFile of syntaxFiles) {
      const content = await ResourceUtils.readRawTextFile(context, rawfilePath(SYNTAX_RAWFILE_DIR, syntaxFile));
      syntaxJsonMap.set(syntaxFile, content);
    }

    let pending: string[] = syntaxFiles.slice();
    let compiledCount = 0;
    while (pending.length > 0) {
      const nextPending: string[] = [];
      let madeProgress = false;

      for (const syntaxFile of pending) {
        try {
          const syntaxJson = syntaxJsonMap.get(syntaxFile);
          this.commonEngine.compileJson(syntaxJson !== undefined ? syntaxJson : '');
          compiledCount++;
          madeProgress = true;
        } catch (error) {
          if (error instanceof sweetline.SyntaxCompileError
            && error.errorCode === sweetline.SyntaxCompileError.ERR_IMPORT_SYNTAX_NOT_FOUND) {
            nextPending.push(syntaxFile);
            continue;
          }
          throw new Error(`${syntaxFile}: ${this.describeError(error)}`);
        }
      }

      if (!madeProgress && nextPending.length > 0) {
        throw new Error(`Unresolved syntax imports: ${nextPending.join(', ')}`);
      }
      pending = nextPending;
    }
    return compiledCount;
  }

  private describeError(error: Object): string {
    if (error instanceof Error) {
      return error.message;
    }
    return `${error}`;
  }

  /**
   * Load example file list from rawfile resources.
   */
  private loadExampleFiles(exampleFileList?: string[], syntaxFileList?: string[]): void {
    try {
      const files: string[] = [];
      let exampleFiles: string[] = [];
      let syntaxFiles: string[] = [];
      if (exampleFileList !== undefined) {
        exampleFiles = exampleFileList;
      } else {
        const context = this.getUIContext().getHostContext();
        if (context !== undefined) {
          exampleFiles = ResourceUtils.listRawFileNames(context, EXAMPLE_RAWFILE_DIR);
        }
      }
      if (syntaxFileList !== undefined) {
        syntaxFiles = syntaxFileList;
      } else {
        const context = this.getUIContext().getHostContext();
        if (context !== undefined) {
          syntaxFiles = ResourceUtils.listRawFileNames(context, SYNTAX_RAWFILE_DIR);
        }
      }
      for (const name of exampleFiles) {
        files.push(name);
      }
      if (syntaxFiles.includes(SYNTAX_SAMPLE_FILE)) {
        files.push(SYNTAX_SAMPLE_FILE);
      }
      files.sort();
      this.exampleFiles = files;
      if (files.length > 0) {
        this.selectedFileIndex = 0;
        this.highlightFile(files[0]);
      }
    } catch (error) {
      console.error(TAG, `Failed to list rawfile files: ${error}`);
    }
  }

  private resolveDemoSampleRawfilePath(fileName: string): string {
    if (fileName === SYNTAX_SAMPLE_FILE) {
      return rawfilePath(SYNTAX_RAWFILE_DIR, fileName);
    }
    return rawfilePath(EXAMPLE_RAWFILE_DIR, fileName);
  }

  /**
   * Re-highlight the currently selected file after a theme switch.
   */
  private reHighlightCurrentFile(): void {
    if (this.selectedFileIndex >= 0 && this.selectedFileIndex < this.exampleFiles.length) {
      this.highlightFile(this.exampleFiles[this.selectedFileIndex]);
    }
  }

  /**
   * Trigger highlighting for the given demo file.
   */
  private highlightFile(testFileName: string): void {
    if (!this.hasPreparedSyntaxes) {
      return;
    }
    void this.highlight(testFileName);
  }

  /**
   * Perform syntax highlighting and bracket pair analysis for a demo file.
   */
  private async highlight(testFileName: string): Promise<void> {
    try {
      const context = this.getUIContext().getHostContext();
      const testCode = await ResourceUtils.readRawTextFile(context, this.resolveDemoSampleRawfilePath(testFileName));

      if (this.documentAnalyzer !== null) {
        this.documentAnalyzer.close();
        this.documentAnalyzer = null;
      }

      const document = new sweetline.Document(testFileName, testCode);
      const loadStart = Date.now();
      this.documentAnalyzer = this.commonEngine.createDocumentAnalyzer(document);
      document.close();
      const loadTime = Date.now() - loadStart;
      console.info(TAG, `createDocumentAnalyzer: ${loadTime}ms`);
      if (this.documentAnalyzer === null) {
        this.analyzeTime = this.syntaxWarmupSummary.length > 0
          ? `${this.syntaxWarmupSummary} | No matching syntax for ${testFileName}`
          : `No matching syntax for ${testFileName}`;
        this.renderVersion++;
        this.highlightSpans = testCode.length > 0 ? [{ text: testCode, color: this.currentTheme.textColor }] : [];
        return;
      }

      const analyzeStart = Date.now();
      const highlight = this.documentAnalyzer.analyze(sweetline.ColumnUnit.UTF16_CODE_UNITS);
      const brackets = this.documentAnalyzer.analyzeBracketPairs(sweetline.ColumnUnit.UTF16_CODE_UNITS);
      const analyzeElapsed = Date.now() - analyzeStart;
      console.info(TAG, `analyze: ${analyzeElapsed}ms`);
      this.analyzeTime = this.syntaxWarmupSummary.length > 0
        ? `${this.syntaxWarmupSummary} | Load: ${loadTime}ms | Analyze: ${analyzeElapsed}ms`
        : `Load: ${loadTime}ms | Analyze: ${analyzeElapsed}ms`;

      this.buildSpanItems(testCode, highlight, brackets);
    } catch (e) {
      console.error(TAG, `Highlight analysis error: ${e}`);
    }
  }

  /**
   * Build flat HighlightResult and BracketResult into SpanItem array for rendering.
   */
  private buildSpanItems(fullText: string, highlight: sweetline.HighlightResult,
                         brackets: sweetline.BracketResult | null): void {
    const items: SpanItem[] = [];
    const lines = fullText.split(/\r\n|\r|\n/);

    const lineBracketMap = new Map<number, sweetline.LineBrackets>();
    if (brackets !== null) {
      for (let i = 0; i < brackets.lines.length; i++) {
        lineBracketMap.set(brackets.startLine + i, brackets.lines[i]);
      }
    }

    for (let lineNum = 0; lineNum < lines.length; lineNum++) {
      const lineText = lines[lineNum];
      const lineBrackets = lineBracketMap.get(lineNum);

      if (lineNum > 0) {
        items.push({ text: '\n', color: this.currentTheme.textColor });
      }

      const relLine = lineNum - highlight.startLine;
      const lineEntry = (relLine >= 0 && relLine < highlight.lines.length)
        ? highlight.lines[relLine]
        : null;
      if (lineEntry === null || lineEntry.tokenCount <= 0) {
        if (lineText.length > 0) {
          this.pushTextWithBracketColors(
            items, lineText, 0, lineText.length, this.currentTheme.textColor, lineBrackets);
        }
        continue;
      }

      let lastCol = 0;
      const tokenStartIdx = lineEntry.tokenOffset;
      const tokenEndIdx = Math.min(tokenStartIdx + lineEntry.tokenCount, highlight.tokens.length);
      for (let t = tokenStartIdx; t < tokenEndIdx; t++) {
        const token = highlight.tokens[t];
        const startCol = this.clampColumn(token.start, lineText.length);
        const endCol = this.clampColumn(token.start + token.length, lineText.length);

        if (startCol > lastCol) {
          this.pushTextWithBracketColors(
            items, lineText, lastCol, startCol, this.currentTheme.textColor, lineBrackets);
        }
        if (endCol > startCol) {
          const color = token.styleId > 0
            ? this.currentTheme.getColor(token.styleId)
            : this.currentTheme.textColor;
          this.pushTextWithBracketColors(items, lineText, startCol, endCol, color, lineBrackets);
          lastCol = Math.max(lastCol, endCol);
        }
      }

      if (lastCol < lineText.length) {
        this.pushTextWithBracketColors(
          items, lineText, lastCol, lineText.length, this.currentTheme.textColor, lineBrackets);
      }
    }

    this.renderVersion++;
    this.highlightSpans = items;
  }

  private pushTextWithBracketColors(items: SpanItem[], lineText: string, startCol: number, endCol: number,
                                    baseColor: number, lineBrackets?: sweetline.LineBrackets): void {
    const start = this.clampColumn(startCol, lineText.length);
    const end = this.clampColumn(endCol, lineText.length);
    if (end <= start) {
      return;
    }
    const tokens = this.collectBracketTokens(lineText, start, end, lineBrackets);
    if (tokens.length === 0) {
      items.push({ text: lineText.substring(start, end), color: baseColor });
      return;
    }

    let cursor = start;
    for (let i = 0; i < tokens.length; i++) {
      const token = tokens[i];
      if (token.start > cursor) {
        items.push({ text: lineText.substring(cursor, token.start), color: baseColor });
      }
      items.push({ text: lineText.substring(token.start, token.end), color: token.color });
      cursor = Math.max(cursor, token.end);
    }
    if (cursor < end) {
      items.push({ text: lineText.substring(cursor, end), color: baseColor });
    }
  }

  private collectBracketTokens(lineText: string, startCol: number, endCol: number,
                               lineBrackets?: sweetline.LineBrackets): BracketRenderToken[] {
    const tokens: BracketRenderToken[] = [];
    if (lineBrackets === undefined || lineBrackets.tokens.length === 0) {
      return tokens;
    }
    for (let i = 0; i < lineBrackets.tokens.length; i++) {
      const token = lineBrackets.tokens[i];
      const tokenStart = this.clampColumn(token.range.start.column, lineText.length);
      const tokenEnd = this.clampColumn(token.range.end.column, lineText.length);
      if (tokenEnd <= startCol || tokenStart >= endCol) {
        continue;
      }
      const clippedStart = Math.max(startCol, tokenStart);
      const clippedEnd = Math.min(endCol, tokenEnd);
      if (clippedEnd <= clippedStart) {
        continue;
      }
      tokens.push({
        start: clippedStart,
        end: clippedEnd,
        color: this.bracketColor(token)
      });
    }
    return tokens;
  }

  private bracketColor(token: sweetline.BracketToken): number {
    if (token.state === sweetline.BracketMatchState.UNMATCHED) {
      return 0xFFFF6B6B;
    }
    const color = this.bracketPalette[Math.abs(token.depth) % this.bracketPalette.length];
    if (token.state === sweetline.BracketMatchState.UNKNOWN) {
      return (color & 0x00FFFFFF) | 0xAA000000;
    }
    return color;
  }

  private clampColumn(value: number, maxValue: number): number {
    return Math.max(0, Math.min(value, maxValue));
  }

  /**
   * Convert ARGB integer color value to an ArkTS rgba string.
   */
  private argbToColor(argb: number): string {
    const a = (argb >>> 24) & 0xFF;
    const r = (argb >>> 16) & 0xFF;
    const g = (argb >>> 8) & 0xFF;
    const b = argb & 0xFF;
    return `rgba(${r},${g},${b},${(a / 255).toFixed(2)})`;
  }
}
