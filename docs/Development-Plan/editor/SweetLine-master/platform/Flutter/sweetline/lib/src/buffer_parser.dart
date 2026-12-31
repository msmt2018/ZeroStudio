part of '../sweetline.dart';

final class _BufferParser {
  static HighlightResult readHighlightResult(
    bindings.sl_highlight_out_t out,
    ColumnUnit columnUnit,
  ) {
    final lineCount = out.lines_count;
    final tokenCount = out.tokens_count;

    final lines = lineCount == 0
        ? const <LineEntry>[]
        : List<LineEntry>.generate(lineCount, (index) {
            final entry = (out.lines + index).ref;
            return LineEntry(
              tokenOffset: entry.token_offset,
              tokenCount: entry.token_count,
              endState: entry.end_state,
              flags: entry.flags,
            );
          }, growable: false);

    final tokens = tokenCount == 0
        ? const <Token>[]
        : List<Token>.generate(tokenCount, (index) {
            final token = (out.tokens + index).ref;
            return Token(
              start: token.start,
              length: token.length,
              styleId: token.style_id,
              flags: token.flags,
            );
          }, growable: false);

    return HighlightResult(
      startLine: out.start_line,
      totalLineCount: out.total_line_count,
      exactFrontierLine: out.exact_frontier_line,
      columnUnit: columnUnit,
      status: _fromNativeAdvanceStatus(out.status),
      isApproximate: out.is_approximate,
      lines: lines,
      tokens: tokens,
    );
  }

  static IndentGuideResult readIndentGuideResult(
    ffi.Pointer<ffi.Int32> bufferPtr,
    int length,
  ) {
    if (bufferPtr == ffi.nullptr || length < 4) {
      return const IndentGuideResult();
    }

    final data = bufferPtr.asTypedList(length);
    final guideCount = math.max(0, data[0]);
    final lineStateCount = math.max(0, data[1]);
    final startLine = data[2];
    final totalLineCount = data[3];

    var index = 4;
    final guideLines = <IndentGuideLine>[];
    for (var i = 0; i < guideCount && index + 8 <= length; i++) {
      final column = data[index++];
      final guideStartLine = data[index++];
      final guideEndLine = data[index++];
      final nestingLevel = data[index++];
      final scopeRuleId = data[index++];
      final continuesBefore = data[index++] != 0;
      final continuesAfter = data[index++] != 0;
      final branchCount = math.max(0, data[index++]);

      final branches = <BranchPoint>[];
      for (var b = 0; b < branchCount && index + 2 <= length; b++) {
        final branchLine = data[index++];
        final branchCol = data[index++];
        branches.add(BranchPoint(branchLine, branchCol));
      }

      guideLines.add(
        IndentGuideLine(
          column: column,
          startLine: guideStartLine,
          endLine: guideEndLine,
          nestingLevel: nestingLevel,
          scopeRuleId: scopeRuleId,
          continuesBefore: continuesBefore,
          continuesAfter: continuesAfter,
          branches: branches,
        ),
      );
    }

    final lineStates = <LineScopeState>[];
    for (var i = 0; i < lineStateCount && index + 4 <= length; i++) {
      final nestingLevel = data[index++];
      final scopeStateValue = data[index++];
      final scopeColumn = data[index++];
      final indentLevel = data[index++];
      lineStates.add(
        LineScopeState(
          nestingLevel: nestingLevel,
          scopeState: switch (scopeStateValue) {
            0 => ScopeState.start,
            1 => ScopeState.end,
            _ => ScopeState.content,
          },
          scopeColumn: scopeColumn,
          indentLevel: indentLevel,
        ),
      );
    }

    return IndentGuideResult(
      startLine: startLine,
      totalLineCount: totalLineCount,
      guideLines: guideLines,
      lineStates: lineStates,
    );
  }

  static BracketResult readBracketResult(
    ffi.Pointer<ffi.Int32> bufferPtr,
    int length,
  ) {
    if (bufferPtr == ffi.nullptr || length < 4) {
      return const BracketResult();
    }

    final data = bufferPtr.asTypedList(length);
    final startLine = data[0];
    final totalLineCount = data[1];
    final visibleLineCount = math.max(0, data[2]);
    final tokenStride = data[3];
    if (tokenStride < 8) {
      return BracketResult(
        startLine: startLine,
        totalLineCount: totalLineCount,
      );
    }

    var index = 4;
    final lines = <LineBrackets>[];
    for (var i = 0; i < visibleLineCount && index < length; i++) {
      final line = startLine + i;
      final tokenCount = math.max(0, data[index++]);
      final tokens = <BracketToken>[];
      for (var t = 0; t < tokenCount && index + tokenStride <= length; t++) {
        final startCol = data[index];
        final endCol = data[index + 1];
        final depth = data[index + 2];
        final kindValue = data[index + 3];
        final stateValue = data[index + 4];
        final partnerLine = data[index + 5];
        final partnerStartCol = data[index + 6];
        final partnerEndCol = data[index + 7];
        index += tokenStride;

        final state = switch (stateValue) {
          0 => BracketMatchState.matched,
          1 => BracketMatchState.unmatched,
          _ => BracketMatchState.unknown,
        };
        final range = TextRange(
          TextPosition(line, startCol),
          TextPosition(line, endCol),
        );
        final partnerRange = state == BracketMatchState.matched
            ? TextRange(
                TextPosition(partnerLine, partnerStartCol),
                TextPosition(partnerLine, partnerEndCol),
              )
            : null;

        tokens.add(
          BracketToken(
            range: range,
            depth: depth,
            kind: kindValue == 1 ? BracketKind.close : BracketKind.open,
            state: state,
            partnerRange: partnerRange,
          ),
        );
      }
      lines.add(LineBrackets(tokens));
    }

    return BracketResult(
      startLine: startLine,
      totalLineCount: totalLineCount,
      lines: lines,
    );
  }
}
