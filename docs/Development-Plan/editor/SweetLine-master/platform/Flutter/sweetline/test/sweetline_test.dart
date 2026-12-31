import 'dart:io';

import 'package:sweetline/sweetline.dart';
import 'package:test/test.dart';

const String _miniLangJson = r'''
{
  "name": "mini",
  "fileSuffixes": [".mini"],
  "scopeRules": {
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}", "branches": ["case"] }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "{", "end": "}" },
      { "start": "(", "end": ")" },
      { "start": "[", "end": "]" }
    ]
  },
  "states": {
    "default": [
      { "pattern": "\\b(?:if|else|case|fn|let|return)\\b", "style": "keyword" },
      { "pattern": "\"[^\"]*\"", "style": "string" },
      { "pattern": "\\b\\d+\\b", "style": "number" },
      { "pattern": "//[^\\n]*", "style": "comment" },
      { "pattern": "/\\*", "style": "comment", "state": "blockComment" }
    ],
    "blockComment": [
      { "pattern": "\\*/", "style": "comment", "state": "default" },
      { "pattern": "[^*]+|\\*", "style": "comment" }
    ]
  }
}
''';

const String _inlineStyleJson = r'''
{
  "name": "inline_mini",
  "fileSuffixes": [".imini"],
  "styles": [
    {
      "name": "keyword",
      "foreground": "#FF569CD6",
      "background": "#FF1E1E1E",
      "tags": ["bold", "italic"]
    },
    {
      "name": "deprecated",
      "foreground": "#FFFF5555",
      "tags": ["strikethrough"]
    }
  ],
  "states": {
    "default": [
      { "pattern": "\\bfn\\b", "style": "keyword" },
      { "pattern": "\\bold\\b", "style": "deprecated" }
    ]
  }
}
''';

final class _ListLineSource implements LineSource {
  _ListLineSource(List<String> initialLines)
    : lines = List<String>.from(initialLines);

  final List<String> lines;

  @override
  int get lineCount => lines.length;

  @override
  String? readLine(int line) {
    if (line < 0 || line >= lines.length) {
      return null;
    }
    return lines[line];
  }
}

void main() {
  group('Engine configuration, styles, palette, and errors', () {
    test('registers styles, macros, inline palette, and compiles file', () {
      final engine = Engine();
      try {
        engine.registerStyle('keyword', 1);
        engine.registerStyle('string', 2);
        engine.registerStyle('number', 3);
        engine.registerStyle('comment', 4);

        expect(engine.getStyleName(1), 'keyword');
        expect(engine.getStyleName(2), 'string');

        engine.defineMacro('MACOS');
        engine.undefineMacro('MACOS');

        engine.compileJson(_miniLangJson);
        engine.compileJson(_inlineStyleJson, inlineStyle: true);

        expect(engine.getPalette('does_not_exist'), isNull);

        final palette = engine.getPalette('inline_mini');
        expect(palette, isNotNull);
        expect(palette!.hasInlineStyles, isTrue);
        expect(palette.length, greaterThanOrEqualTo(3));

        final keywordStyle = palette.styleOf(1);
        expect(keywordStyle.foreground, 0xFF569CD6);
        expect(keywordStyle.background, 0xFF1E1E1E);
        expect(keywordStyle.isBold, isTrue);
        expect(keywordStyle.isItalic, isTrue);
        expect(keywordStyle.isStrikethrough, isFalse);

        final deprecatedStyle = palette.styleOf(2);
        expect(deprecatedStyle.foreground, 0xFFFF5555);
        expect(deprecatedStyle.isBold, isFalse);
        expect(deprecatedStyle.isStrikethrough, isTrue);

        final tempDir = Directory.systemTemp.createTempSync('sweetline_test_');
        try {
          final syntaxFile = File('${tempDir.path}/mini_file.json');
          syntaxFile.writeAsStringSync(_miniLangJson);
          engine.compileFile(syntaxFile.path);
        } finally {
          tempDir.deleteSync(recursive: true);
        }
      } finally {
        engine.close();
      }
    });

    test('throws SyntaxCompileError with matching native codes', () {
      final engine = Engine();
      try {
        expect(
          () => engine.compileJson('{invalid json'),
          throwsA(
            isA<SyntaxCompileError>().having(
              (e) => e.errorCode,
              'errorCode',
              SyntaxCompileError.errJsonInvalid,
            ),
          ),
        );

        expect(
          () => engine.compileJson('{}'),
          throwsA(
            isA<SyntaxCompileError>().having(
              (e) => e.errorCode,
              'errorCode',
              SyntaxCompileError.errJsonPropertyMissed,
            ),
          ),
        );

        expect(
          () => engine.compileFile('/nonexistent/sweetline/missing.json'),
          throwsA(
            isA<SyntaxCompileError>().having(
              (e) => e.errorCode,
              'errorCode',
              SyntaxCompileError.errFileNotExists,
            ),
          ),
        );

        expect(
          () => engine.compileJson(_miniLangJson, inlineStyle: true),
          throwsA(isA<SyntaxCompileError>()),
        );
      } finally {
        engine.close();
      }
    });
  });

  group('Engine one-shot analysis', () {
    late Engine engine;

    setUp(() {
      engine = Engine();
      engine.registerStyle('keyword', 1);
      engine.registerStyle('string', 2);
      engine.registerStyle('number', 3);
      engine.registerStyle('comment', 4);
      engine.compileJson(_miniLangJson);
    });

    tearDown(() {
      engine.close();
    });

    test(
      'highlights text with accurate UTF-16, UTF-8 byte, and code point columns',
      () {
        const line = 'let s = "😀中" // ok';
        final utf16 = engine.highlightText(
          'sample.mini',
          line,
          columnUnit: ColumnUnit.utf16CodeUnits,
        );
        final utf8Bytes = engine.highlightText(
          'sample.mini',
          line,
          columnUnit: ColumnUnit.utf8Bytes,
        );
        final codePoints = engine.highlightText(
          'sample.mini',
          line,
          columnUnit: ColumnUnit.utf8CodePoints,
        );

        expect(utf16.lines.length, 1);
        expect(utf16.columnUnit, ColumnUnit.utf16CodeUnits);
        expect(utf16.spanCount, greaterThanOrEqualTo(3));

        final utf16Tokens = utf16.tokensOfLine(0);
        final commentUtf16 = utf16Tokens.last;
        expect(line.substring(commentUtf16.start, commentUtf16.end), '// ok');

        final commentBytes = utf8Bytes.tokensOfLine(0).last;
        final commentPoints = codePoints.tokensOfLine(0).last;
        expect(commentBytes.start, greaterThan(commentUtf16.start));
        expect(commentUtf16.start, greaterThan(commentPoints.start));
      },
    );

    test('analyzes lines incrementally across block comment state', () {
      final line0 = engine.analyzeLine('mini', 'let x = /* start');
      expect(line0.tokens, isNotEmpty);
      expect(line0.endState, isNot(0));
      expect(line0.isTruncated, isFalse);

      final line1 = engine.analyzeLine(
        'mini',
        'still comment */ return 42',
        startState: line0.endState,
      );
      expect(line1.endState, 0);
      expect(line1.tokens.any((t) => t.styleId == 4), isTrue);
      expect(line1.tokens.any((t) => t.styleId == 1), isTrue);
      expect(line1.tokens.any((t) => t.styleId == 3), isTrue);
    });

    test(
      'computes indent guides and bracket pairs including large buffer growth',
      () {
        final buffer = StringBuffer()..writeln('fn main() {');
        for (var i = 0; i < 120; i++) {
          buffer.writeln('  if (x) {');
          buffer.writeln('    case $i:');
          buffer.writeln('      let v$i = $i;');
          buffer.writeln('      return $i;');
          buffer.writeln('  }');
        }
        buffer.write('}');
        final largeSource = buffer.toString();

        final hl = engine.highlightText('big.mini', largeSource);
        expect(hl.lines.length, 1 + 120 * 5 + 1);
        expect(hl.spanCount, greaterThan(500));

        final guides = engine.analyzeIndentGuides('big.mini', largeSource);
        expect(guides.totalLineCount, hl.lines.length);
        expect(guides.guideLines, isNotEmpty);
        expect(guides.guideLines.any((g) => g.branches.isNotEmpty), isTrue);
        expect(guides.lineStates.length, hl.lines.length);

        final brackets = engine.analyzeBracketPairs('big.mini', largeSource);
        expect(brackets.totalLineCount, hl.lines.length);
        expect(brackets.lines.length, hl.lines.length);
        final openBrace = brackets.lines.first.tokens.last;
        expect(openBrace.kind, BracketKind.open);
        expect(openBrace.state, BracketMatchState.matched);
        expect(openBrace.partnerRange?.start.line, hl.lines.length - 1);
      },
    );
  });

  group('Document and DocumentAnalyzer', () {
    late Engine engine;

    setUp(() {
      engine = Engine();
      engine.registerStyle('keyword', 1);
      engine.registerStyle('string', 2);
      engine.registerStyle('number', 3);
      engine.registerStyle('comment', 4);
      engine.compileJson(_miniLangJson);
    });

    tearDown(() {
      engine.close();
    });

    test(
      'supports document CRUD, UTF-16 patching, and DocumentAnalyzer facade',
      () {
        const initial = 'fn demo() {\n  let a = "😀";\n  return 1;\n}';
        final doc = Document('demo.mini', initial);
        final analyzer = engine.createDocumentAnalyzer(
          doc,
          config: const AnalyzerConfig(tabSize: 2),
        );
        expect(analyzer, isNotNull);

        try {
          expect(doc.uri, 'demo.mini');
          expect(doc.lineCount, 4);
          expect(doc.getText(), initial);
          expect(doc.getLine(1), '  let a = "😀";');

          final full = analyzer!.analyze();
          expect(full.lines.length, 4);
          expect(full.isApproximate, isFalse);

          final rangeHl = analyzer.analyzeRange(const LineRange(1, 2));
          expect(rangeHl.startLine, 1);
          expect(rangeHl.lines.length, 2);

          final patched = analyzer.patchAndAnalyze(
            const TextRange(TextPosition(2, 9), TextPosition(2, 10)),
            '99',
          );
          expect(doc.getLine(2), '  return 99;');
          expect(patched.lines.length, 4);

          final patchedSlice = analyzer.patchAndAnalyzeRange(
            const TextRange(TextPosition(1, 13), TextPosition(1, 13)),
            '!',
            const LineRange(1, 2),
          );
          expect(doc.getLine(1), '  let a = "😀!";');
          expect(patchedSlice.startLine, 1);
          expect(patchedSlice.lines.length, 2);

          final guides = analyzer.analyzeIndentGuides();
          expect(guides.guideLines, isNotEmpty);

          final rangedGuides = analyzer.analyzeIndentGuides(
            range: const LineRange(0, 2),
          );
          expect(rangedGuides.startLine, 0);
          expect(rangedGuides.lineStates.length, 2);

          final brackets = analyzer.analyzeBracketPairs();
          expect(brackets.lines.length, 4);

          final match = analyzer.findMatchingBracket(0, 10);
          expect(match, isNotNull);
          expect(match!.selfLine, 0);
          expect(match.selfColumn, 10);
          expect(match.partnerLine, 3);
          expect(match.partnerColumn, 0);
          expect(analyzer.findMatchingBracket(0, 0), isNull);

          doc.setText('let z = 0;');
          expect(doc.lineCount, 1);
          expect(doc.getText(), 'let z = 0;');
        } finally {
          analyzer?.close();
        }

        expect(doc.getText(), 'let z = 0;');
        doc.close();
        expect(() => doc.lineCount, throwsStateError);
      },
    );
  });

  group('LineSource + Analyzer incremental pipeline', () {
    test(
      'bridges LineSource via NativeCallable, budgets, cancellation, edits, and shared syntax ownership',
      () {
        final engine = Engine();
        engine.registerStyle('keyword', 1);
        engine.registerStyle('string', 2);
        engine.registerStyle('number', 3);
        engine.registerStyle('comment', 4);
        engine.compileJson(_miniLangJson);

        final sourceLines = <String>[
          'fn run() {',
          for (var i = 0; i < 80; i++) '  let x$i = $i;',
          '}',
        ];
        final source = _ListLineSource(sourceLines);

        expect(engine.createAnalyzer('unknown.xyz', source), isNull);
        expect(engine.createAnalyzerBySyntax('unknown', source), isNull);

        final analyzer = engine.createAnalyzer('app.mini', source);
        expect(analyzer, isNotNull);

        // Closing engine early must keep analyzer functional via shared Syntax ownership.
        engine.close();
        expect(() => engine.getStyleName(1), throwsStateError);

        final cancelToken = CancelToken();
        try {
          expect(cancelToken.isCancelled, isFalse);
          cancelToken.cancel();
          expect(cancelToken.isCancelled, isTrue);

          final cancelled = analyzer!.advanceHighlight(
            source.lineCount - 1,
            budget: Budget(cancelToken: cancelToken),
          );
          expect(cancelled.status, AdvanceStatus.cancelled);

          cancelToken.reset();
          expect(cancelToken.isCancelled, isFalse);

          final partial = analyzer.advanceHighlight(
            source.lineCount - 1,
            budget: Budget(maxLines: 10, cancelToken: cancelToken),
          );
          expect(partial.status, AdvanceStatus.budgetExceeded);
          expect(analyzer.highlightFrontier, lessThan(source.lineCount));

          final approx = analyzer.queryHighlight(
            50,
            10,
            mode: HighlightMode.approximate,
          );
          expect(approx.startLine, 50);
          expect(approx.lines.length, 10);

          final complete = analyzer.advanceHighlight(source.lineCount - 1);
          expect(complete.status, AdvanceStatus.complete);
          expect(analyzer.highlightFrontier, source.lineCount);

          final structProgress = analyzer.advanceStructure(
            source.lineCount - 1,
          );
          expect(structProgress.status, AdvanceStatus.complete);
          expect(analyzer.structureFrontier, source.lineCount);

          final match = analyzer.findMatchingBracket(0, 9);
          expect(match, isNotNull);
          expect(match!.partnerLine, source.lineCount - 1);

          source.lines[1] = '  /* open block comment';
          final editRes = analyzer.applyEdit(const LineEdit(1, 1, 1));
          expect(editRes.dirtyStartLine, lessThanOrEqualTo(1));

          final afterEdit = analyzer.queryHighlight(
            0,
            5,
            mode: HighlightMode.exact,
          );
          expect(afterEdit.isApproximate, isFalse);
          expect(afterEdit.tokensOfLine(2).any((t) => t.styleId == 4), isTrue);

          final guides = analyzer.queryIndentGuides(0, 20);
          expect(guides.guideLines, isNotEmpty);

          final brackets = analyzer.queryBracketPairs(0, 20);
          expect(brackets.lines.length, 20);
        } finally {
          cancelToken.close();
          analyzer?.close();
        }

        expect(() => cancelToken.cancel(), throwsStateError);
        expect(() => analyzer.highlightFrontier, throwsStateError);
      },
    );
  });

  group('Real repository syntax grammar smoke test', () {
    test('compiles and highlights syntaxes/dart.json if present', () {
      final dartSyntax = File('../../../syntaxes/dart.json');
      if (!dartSyntax.existsSync()) {
        return;
      }
      final engine = Engine();
      try {
        engine.registerStyle('keyword', 1);
        engine.registerStyle('string', 2);
        engine.registerStyle('number', 3);
        engine.registerStyle('comment', 4);
        engine.registerStyle('class', 5);
        engine.compileFile(dartSyntax.path);

        final res = engine.highlightText(
          'main.dart',
          'class Greeter {\n  String hello() => "hi";\n}',
        );
        expect(res.lines.length, 3);
        expect(res.spanCount, greaterThan(0));
      } finally {
        engine.close();
      }
    });
  });

  group('Edge cases and buffer reallocation paths', () {
    test(
      'handles empty/large Document, explicit syntaxOrFile, unmatched brackets, truncation, and applyEdits',
      () {
        final engine = Engine();
        engine.registerStyle('keyword', 1);
        engine.registerStyle('string', 2);
        engine.registerStyle('number', 3);
        engine.registerStyle('comment', 4);
        engine.compileJson(_miniLangJson);

        final emptyDoc = Document('untitled', '');
        final longLine =
            'let a = ${List<String>.filled(200, '"hello"').join(' + ')};';
        final hugeText = List<String>.filled(20, longLine).join('\n');
        final doc = Document('untitled_no_ext', hugeText);
        final docAnalyzer = engine.createDocumentAnalyzer(
          doc,
          syntaxOrFile: 'mini',
          config: const AnalyzerConfig(maxLineBytes: 64),
        );
        expect(docAnalyzer, isNotNull);

        final source = _ListLineSource(<String>[
          'fn main() {',
          '  let a = (1;',
          '}',
        ]);
        final bySyntax = engine.createAnalyzerBySyntax('mini', source);
        expect(bySyntax, isNotNull);

        try {
          expect(emptyDoc.getText(), '');
          expect(doc.getText(), hugeText);
          expect(doc.getLine(0), longLine);

          final truncated = docAnalyzer!.analyzeRange(const LineRange(0, 1));
          expect(truncated.lines.single.isTruncated, isTrue);

          final brackets = bySyntax!.queryBracketPairs(0, 3);
          final line1Tokens = brackets.lines[1].tokens;
          expect(line1Tokens, hasLength(1));
          expect(line1Tokens.single.state, BracketMatchState.unmatched);
          expect(line1Tokens.single.partnerRange, isNull);

          source.lines[1] = '  let a = (1);';
          final editRes = bySyntax.applyEdits(const <LineEdit>[
            LineEdit(1, 1, 1),
          ], localBudget: const Budget(maxLines: 16));
          expect(editRes.converged, isTrue);

          final fixedBrackets = bySyntax.queryBracketPairs(0, 3);
          expect(
            fixedBrackets.lines[1].tokens.every(
              (t) =>
                  t.state == BracketMatchState.matched &&
                  t.partnerRange != null,
            ),
            isTrue,
          );
        } finally {
          bySyntax?.close();
          docAnalyzer?.close();
          doc.close();
          emptyDoc.close();
          engine.close();
        }
      },
    );
  });
}
