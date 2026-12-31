using System.Drawing.Drawing2D;
using SweetLine;

namespace Demo;

internal sealed class CodeViewControl : Control {
	private const int LineNumberPadding = 12;
	private const int CodeLeftPadding = 8;
	private static readonly TextFormatFlags TextFlags = TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix;

	private readonly Font _codeFont = new("Consolas", 11.5f, FontStyle.Regular, GraphicsUnit.Point);

	private string? _sourceCode;
	private HighlightResult? _highlight;
	private IndentGuideResult? _indentGuides;
	private BracketResult? _bracketPairs;
	private HighlightTheme? _theme;
	private static readonly Color[] BracketPalette = [
		Color.FromArgb(unchecked((int)0xFF7DD3FC)),
		Color.FromArgb(unchecked((int)0xFFF9A8D4)),
		Color.FromArgb(unchecked((int)0xFFFDE047)),
		Color.FromArgb(unchecked((int)0xFF86EFAC)),
		Color.FromArgb(unchecked((int)0xFFC4B5FD)),
		Color.FromArgb(unchecked((int)0xFFFDBA74))
	];

	public CodeViewControl() {
		SetStyle(
			ControlStyles.AllPaintingInWmPaint |
			ControlStyles.OptimizedDoubleBuffer |
			ControlStyles.UserPaint |
			ControlStyles.ResizeRedraw,
			true);

		Font = _codeFont;
		Size = new Size(400, 300);
	}

	public void SetTheme(HighlightTheme theme) {
		_theme = theme;
		Invalidate();
	}

	public void SetHighlightData(string sourceCode, HighlightResult highlight, IndentGuideResult indentGuides, BracketResult bracketPairs) {
		_sourceCode = sourceCode;
		_highlight = highlight;
		_indentGuides = indentGuides;
		_bracketPairs = bracketPairs;
		UpdateCanvasSize();
		Invalidate();
	}

	protected override void OnPaint(PaintEventArgs e) {
		base.OnPaint(e);

		HighlightTheme? currentTheme = _theme;
		if (currentTheme is null) {
			return;
		}

		Graphics g = e.Graphics;
		g.SmoothingMode = SmoothingMode.AntiAlias;
		g.TextRenderingHint = System.Drawing.Text.TextRenderingHint.ClearTypeGridFit;

		Color bgColor = ArgbToColor(currentTheme.BackgroundColor);
		Color textColor = ArgbToColor(currentTheme.TextColor);
		g.Clear(bgColor);

		if (_sourceCode is null || _highlight is null) {
			DrawText(g, "Select a file to highlight", _codeFont, textColor, 20, 20);
			return;
		}

		string[] lines = SplitLines(_sourceCode);
		int lineHeight = MeasureTextHeight(g, _codeFont);
		int lineNumWidth = MeasureTextWidth(g, lines.Length.ToString(), _codeFont) + (LineNumberPadding * 2);
		int charWidth = MeasureTextWidth(g, " ", _codeFont);
		if (charWidth <= 0) {
			charWidth = 8;
		}

		Color gutterBg = BlendColor(bgColor, 0.05f);
		using (SolidBrush gutterBrush = new(gutterBg)) {
			g.FillRectangle(gutterBrush, 0, 0, lineNumWidth, Height);
		}

		using (Pen sepPen = new(BlendColor(bgColor, 0.12f))) {
			g.DrawLine(sepPen, lineNumWidth, 0, lineNumWidth, Height);
		}

		int codeX = lineNumWidth + CodeLeftPadding;
		if (_indentGuides is not null) {
			DrawIndentGuides(g, lineHeight, codeX, charWidth, lines.Length, currentTheme, _indentGuides);
		}

		Color lineNumColor = BlendColor(textColor, bgColor, 0.5f);
		int highlightStart = (int)_highlight.StartLine;
		int highlightLineCount = _highlight.Lines.Count;

		for (int lineNum = 0; lineNum < lines.Length; lineNum++) {
			int y = lineNum * lineHeight;

			string lineNumText = (lineNum + 1).ToString();
			int numWidth = MeasureTextWidth(g, lineNumText, _codeFont);
			int lineNumX = Math.Max(0, lineNumWidth - LineNumberPadding - numWidth);
			DrawText(g, lineNumText, _codeFont, lineNumColor, lineNumX, y);

			string lineText = lines[lineNum];
			LineBrackets? linePairs = GetBracketLine(lineNum);
			int relativeLine = lineNum - highlightStart;
			if (relativeLine < 0 || relativeLine >= highlightLineCount) {
				DrawTextWithBracketColors(g, lineText, 0, lineText.Length, _codeFont, textColor, codeX, y, currentTheme, linePairs);
				continue;
			}

			ReadOnlySpan<Token> tokens = _highlight.GetLineTokens(relativeLine);
			DrawHighlightedLine(g, lineText, tokens, currentTheme, textColor, codeX, y, linePairs);
		}
	}

	protected override void Dispose(bool disposing) {
		if (disposing) {
			_codeFont.Dispose();
		}

		base.Dispose(disposing);
	}

	private void UpdateCanvasSize() {
		if (_sourceCode is null) {
			Size = new Size(400, 300);
			return;
		}

		using Graphics g = CreateGraphics();
		string[] lines = SplitLines(_sourceCode);
		int lineHeight = MeasureTextHeight(g, _codeFont);

		int maxWidth = 0;
		foreach (string line in lines) {
			int width = MeasureTextWidth(g, line, _codeFont);
			maxWidth = Math.Max(maxWidth, width);
		}

		int lineNumWidth = MeasureTextWidth(g, lines.Length.ToString(), _codeFont) + (LineNumberPadding * 2);
		int contentWidth = lineNumWidth + CodeLeftPadding + maxWidth + 24;
		int contentHeight = (lines.Length * lineHeight) + 12;
		Size = new Size(Math.Max(contentWidth, 400), Math.Max(contentHeight, 300));
	}

	private static string[] SplitLines(string text) {
		return text.Replace("\r\n", "\n").Split('\n');
	}

	private void DrawHighlightedLine(Graphics g, string lineText, ReadOnlySpan<Token> tokens, HighlightTheme theme,
		Color defaultColor, int x, int lineTop, LineBrackets? linePairs) {
		int lastCol = 0;
		for (int i = 0; i < tokens.Length; i++) {
			Token token = tokens[i];
			int startCol = (int)Math.Min(token.Start, (uint)lineText.Length);
			int endCol = (int)Math.Min(token.End, (uint)lineText.Length);

			if (startCol > lastCol && lastCol < lineText.Length) {
				x = DrawTextWithBracketColors(g, lineText, lastCol, Math.Min(startCol, lineText.Length),
					_codeFont, defaultColor, x, lineTop, theme, linePairs);
			}

			if (startCol < lineText.Length && endCol > startCol) {
				int argbColor = theme.GetColor(token.StyleId);
				x = DrawTextWithBracketColors(g, lineText, startCol, endCol, _codeFont, ArgbToColor(argbColor), x, lineTop, theme, linePairs);
			}

			lastCol = Math.Max(lastCol, endCol);
		}

		if (lastCol < lineText.Length) {
			DrawTextWithBracketColors(g, lineText, lastCol, lineText.Length, _codeFont, defaultColor, x, lineTop, theme, linePairs);
		}
	}

	private int DrawTextWithBracketColors(Graphics g, string lineText, int startCol, int endCol, Font font, Color baseColor,
		int x, int lineTop, HighlightTheme theme, LineBrackets? linePairs) {
		int start = Math.Clamp(startCol, 0, lineText.Length);
		int end = Math.Clamp(endCol, start, lineText.Length);
		if (end <= start) {
			return x;
		}

		if (linePairs is null || linePairs.Tokens.Count == 0) {
			return DrawTextRun(g, lineText[start..end], font, baseColor, x, lineTop);
		}

		int cursor = start;
		foreach (BracketToken token in linePairs.Tokens) {
			int tokenStart = Math.Clamp((int)token.Range.Start.Column, 0, lineText.Length);
			int tokenEnd = Math.Clamp((int)token.Range.End.Column, tokenStart, lineText.Length);
			if (tokenEnd <= cursor || tokenStart >= end) {
				continue;
			}

			int clippedStart = Math.Max(cursor, Math.Max(start, tokenStart));
			int clippedEnd = Math.Min(end, tokenEnd);
			if (clippedStart > cursor) {
				x = DrawTextRun(g, lineText[cursor..clippedStart], font, baseColor, x, lineTop);
			}

			if (clippedEnd > clippedStart) {
				x = DrawTextRun(g, lineText[clippedStart..clippedEnd], font, BracketColor(token, theme), x, lineTop);
			}

			cursor = Math.Max(cursor, clippedEnd);
		}

		if (cursor < end) {
			x = DrawTextRun(g, lineText[cursor..end], font, baseColor, x, lineTop);
		}

		return x;
	}

	private static int DrawTextRun(Graphics g, string text, Font font, Color color, int x, int y) {
		DrawText(g, text, font, color, x, y);
		return x + MeasureTextWidth(g, text, font);
	}

	private LineBrackets? GetBracketLine(int lineNum) {
		if (_bracketPairs is null) {
			return null;
		}

		int lineIndex = lineNum - (int)_bracketPairs.StartLine;
		return lineIndex >= 0 && lineIndex < _bracketPairs.Lines.Count
			? _bracketPairs.Lines[lineIndex]
			: null;
	}

	private static Color BracketColor(BracketToken token, HighlightTheme theme) {
		if (token.State == BracketMatchState.Unmatched) {
			return Color.FromArgb(unchecked((int)0xFFFF6B6B));
		}

		int colorIndex = ((token.Depth % BracketPalette.Length) + BracketPalette.Length) % BracketPalette.Length;
		Color color = BracketPalette[colorIndex];
		return token.State == BracketMatchState.Unknown
			? BlendColor(color, ArgbToColor(theme.BackgroundColor), 0.68f)
			: color;
	}

	private static void DrawIndentGuides(Graphics g, int lineHeight, int codeX, int charWidth, int totalLines,
		HighlightTheme theme, IndentGuideResult guides) {
		Color guideColor = BlendColor(ArgbToColor(theme.TextColor), ArgbToColor(theme.BackgroundColor), 0.35f);
		using Pen pen = new(guideColor, 1f) { DashPattern = [2f, 3f] };

		foreach (IndentGuideLine guide in guides.GuideLines) {
			int innerStart = guide.StartLine + 1;
			int innerEnd = guide.EndLine - 1;
			if (innerStart > innerEnd) {
				continue;
			}

			int x = codeX + (guide.Column * charWidth);
			int y1 = innerStart * lineHeight;
			int y2 = (Math.Min(innerEnd, totalLines - 1) * lineHeight) + lineHeight;
			g.DrawLine(pen, x, y1, x, y2);
		}
	}

	private static Color ArgbToColor(int argb) => Color.FromArgb(argb);

	private static Color BlendColor(Color color, float brighten) {
		int r = Math.Min(255, (int)(color.R + (255 * brighten)));
		int g = Math.Min(255, (int)(color.G + (255 * brighten)));
		int b = Math.Min(255, (int)(color.B + (255 * brighten)));
		return Color.FromArgb(r, g, b);
	}

	private static Color BlendColor(Color c1, Color c2, float ratio) {
		int r = (int)((c1.R * ratio) + (c2.R * (1f - ratio)));
		int g = (int)((c1.G * ratio) + (c2.G * (1f - ratio)));
		int b = (int)((c1.B * ratio) + (c2.B * (1f - ratio)));
		return Color.FromArgb(Clamp(r), Clamp(g), Clamp(b));
	}

	private static int Clamp(int value) => Math.Max(0, Math.Min(255, value));

	private static int MeasureTextHeight(Graphics g, Font font) {
		int h = TextRenderer.MeasureText(g, "A", font, new Size(int.MaxValue, int.MaxValue), TextFlags).Height;
		return h > 0 ? h : font.Height + 2;
	}

	private static int MeasureTextWidth(Graphics g, string text, Font font) {
		if (string.IsNullOrEmpty(text)) {
			return 0;
		}

		return TextRenderer.MeasureText(g, text, font, new Size(int.MaxValue, int.MaxValue), TextFlags).Width;
	}

	private static void DrawText(Graphics g, string text, Font font, Color color, int x, int y) {
		if (string.IsNullOrEmpty(text)) {
			return;
		}

		TextRenderer.DrawText(g, text, font, new Point(x, y), color, TextFlags);
	}
}
