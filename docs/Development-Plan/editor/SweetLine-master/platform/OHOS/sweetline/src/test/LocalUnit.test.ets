import { describe, it, expect } from '@ohos/hypium';
import { sweetline } from '../main/ets/Index';

class ArrayLineSource implements sweetline.LineSource {
  private readonly lines: Array<string>;

  public constructor(lines: Array<string>) {
    this.lines = lines;
  }

  public lineCount(): number {
    return this.lines.length;
  }

  public readLine(line: number): string | null {
    if (line < 0 || line >= this.lines.length) {
      return null;
    }
    return this.lines[line];
  }
}

export default function localUnitTest() {
  describe('sweetlineV2LocalUnitTest', () => {
    it('dataModelsAndEnums', 0, () => {
      expect(sweetline.ColumnUnit.UTF8_BYTES).assertEqual(0);
      expect(sweetline.ColumnUnit.UTF8_CODEPOINTS).assertEqual(1);
      expect(sweetline.ColumnUnit.UTF16_CODE_UNITS).assertEqual(2);
      expect(sweetline.AdvanceStatus.COMPLETE).assertEqual(0);
      expect(sweetline.HighlightMode.EXACT).assertEqual(0);
      expect(sweetline.HighlightMode.APPROXIMATE).assertEqual(1);

      const range = new sweetline.TextRange(new sweetline.Position(1, 2), new sweetline.Position(1, 6));
      expect(range.contains(new sweetline.Position(1, 4))).assertTrue();
      expect(range.contains(new sweetline.Position(2, 0))).assertFalse();

      const style = new sweetline.Style(0xFF569CD6, 0, sweetline.Style.FLAG_BOLD | sweetline.Style.FLAG_ITALIC);
      expect(style.isBold()).assertTrue();
      expect(style.isItalic()).assertTrue();
      expect(style.isStrikethrough()).assertFalse();

      const palette = new sweetline.StylePalette(['default', 'keyword'], [new sweetline.Style(), style], true);
      expect(palette.styleName(1)).assertEqual('keyword');
      expect(palette.styleName(99)).assertEqual('default');
      expect(palette.style(1).foreground).assertEqual(0xFF569CD6);

      const result = new sweetline.HighlightResult();
      result.lines.push(new sweetline.LineEntry(0, 1, 0, sweetline.LineEntry.FLAG_TRUNCATED));
      result.tokens.push(new sweetline.Token(0, 3, 1, 0));
      expect(result.spanCount()).assertEqual(1);
      expect(result.lines[0].isTruncated()).assertTrue();
      expect(result.tokensOfLine(0).length).assertEqual(1);
      expect(result.tokensOfLine(0)[0].styleId).assertEqual(1);
    });

    it('documentAndEngineWorkflow', 0, () => {
      const engine = new sweetline.Engine();
      engine.defineMacro('OHOS');
      expect(engine.isMacroDefined('OHOS')).assertTrue();
      engine.undefineMacro('OHOS');
      expect(engine.isMacroDefined('OHOS')).assertFalse();

      engine.registerStyle('keyword', 1);
      expect(engine.styleName(1)).assertEqual('keyword');

      const syntaxName = engine.compileJson('{"name":"demo","states":{"default":[]}}');
      expect(syntaxName).assertEqual('demo');
      const palette = engine.getPalette('demo');
      expect(palette !== null).assertTrue();

      const doc = new sweetline.Document('sample.demo', 'int a = 1;\nint b = 2;');
      expect(doc.uri()).assertEqual('sample.demo');
      expect(doc.lineCount()).assertEqual(2);
      expect(doc.lineText(1)).assertEqual('int b = 2;');

      const edit = doc.patch(
        new sweetline.TextRange(new sweetline.Position(0, 4), new sweetline.Position(0, 5)), 'x');
      expect(edit.startLine).assertEqual(0);
      expect(doc.lineText(0)).assertEqual('int x = 1;');

      const docAnalyzer = engine.createDocumentAnalyzer(doc, 'demo', new sweetline.AnalyzerConfig());
      expect(docAnalyzer !== null).assertTrue();
      if (docAnalyzer !== null) {
        const full = docAnalyzer.analyze();
        expect(full.lines.length).assertEqual(2);
        const range = docAnalyzer.analyzeRange(new sweetline.LineRange(0, 1));
        expect(range.lines.length).assertEqual(1);
        const core = docAnalyzer.core();
        expect(core !== null).assertTrue();
        if (core !== null) {
          const adv = core.advanceHighlight(1, new sweetline.Budget(10, 0, 0, false));
          expect(adv.status).assertEqual(sweetline.AdvanceStatus.COMPLETE);
          core.close();
        }
        const sharedDoc = docAnalyzer.document();
        expect(sharedDoc !== null).assertTrue();
        sharedDoc?.close();
        docAnalyzer.close();
      }

      const source = new ArrayLineSource(['fn main() {', '}']);
      const analyzer = engine.createAnalyzerBySyntax('demo', source);
      expect(analyzer !== null).assertTrue();
      if (analyzer !== null) {
        const editResult = analyzer.applyEdit(new sweetline.LineEdit(0, 0, 0));
        expect(editResult.converged).assertTrue();
        const slice = analyzer.queryHighlight(0, 2);
        expect(slice.lines.length).assertEqual(2);
        analyzer.close();
      }

      doc.close();
      engine.close();
    });

    it('syntaxCompileErrorShape', 0, () => {
      const err = new sweetline.SyntaxCompileError(
        sweetline.SyntaxCompileError.ERR_JSON_INVALID, 'invalid syntax');
      expect(err.name).assertEqual('SyntaxCompileError');
      expect(err.errorCode).assertEqual(-5);
      expect(err.message).assertEqual('invalid syntax');
    });
  });
}
