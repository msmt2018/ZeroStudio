import AppKit
import SwiftUI
import SweetLine

struct HighlightedCodeView: NSViewRepresentable {
    let source: String
    let highlight: HighlightResult?
    let indentGuides: IndentGuideResult?
    let bracketPairs: BracketResult?
    let theme: HighlightTheme

    static func preferredSize(source: String, minimumSize: CGSize) -> CGSize {
        HighlightedCodeNSView.preferredSize(source: source, minimumSize: minimumSize)
    }

    func makeNSView(context: Context) -> HighlightedCodeNSView {
        HighlightedCodeNSView()
    }

    func updateNSView(_ nsView: HighlightedCodeNSView, context: Context) {
        nsView.source = source
        nsView.highlight = highlight
        nsView.indentGuides = indentGuides
        nsView.bracketPairs = bracketPairs
        nsView.theme = theme
    }
}

final class HighlightedCodeNSView: NSView {
    private static let lineNumberPadding: CGFloat = 12
    private static let codeLeftPadding: CGFloat = 8
    private static let textTopPadding: CGFloat = 6
    private static let textBottomPadding: CGFloat = 10
    private static let rightPadding: CGFloat = 24
    private static let codeFont = NSFont.monospacedSystemFont(ofSize: 14, weight: .regular)
    private static let bracketPalette: [NSColor] = [
        nsColor(argb: 0xFF7DD3FC),
        nsColor(argb: 0xFFF9A8D4),
        nsColor(argb: 0xFFFDE047),
        nsColor(argb: 0xFF86EFAC),
        nsColor(argb: 0xFFC4B5FD),
        nsColor(argb: 0xFFFDBA74),
    ]

    var source = "" { didSet { needsDisplay = true } }
    var highlight: HighlightResult? { didSet { needsDisplay = true } }
    var indentGuides: IndentGuideResult? { didSet { needsDisplay = true } }
    var bracketPairs: BracketResult? { didSet { needsDisplay = true } }
    var theme = HighlightTheme.sweetLineDark() { didSet { needsDisplay = true } }

    override var isFlipped: Bool { true }

    static func preferredSize(source: String, minimumSize: CGSize) -> CGSize {
        let lines = splitLines(source)
        let attributes: [NSAttributedString.Key: Any] = [.font: codeFont]
        let lineHeight = codeFont.ascender - codeFont.descender + codeFont.leading
        let maxLineWidth = lines.reduce(CGFloat(0)) { width, line in
            max(width, NSString(string: line).size(withAttributes: attributes).width)
        }
        let lineNumberWidth = NSString(string: String(max(lines.count, 1))).size(withAttributes: attributes).width + lineNumberPadding * 2
        let width = lineNumberWidth + codeLeftPadding + maxLineWidth + rightPadding
        let height = textTopPadding + CGFloat(max(lines.count, 1)) * lineHeight + textBottomPadding
        return CGSize(width: max(width, minimumSize.width), height: max(height, minimumSize.height))
    }

    override func draw(_ dirtyRect: NSRect) {
        super.draw(dirtyRect)

        let lines = Self.splitLines(source)
        let lineHeight = Self.codeFont.ascender - Self.codeFont.descender + Self.codeFont.leading
        let attributes: [NSAttributedString.Key: Any] = [.font: Self.codeFont]
        let lineNumberWidth = NSString(string: String(max(lines.count, 1))).size(withAttributes: attributes).width + Self.lineNumberPadding * 2
        let codeX = lineNumberWidth + Self.codeLeftPadding

        theme.backgroundNSColor.setFill()
        dirtyRect.fill()

        drawGutter(lineNumberWidth: lineNumberWidth)
        drawIndentGuides(codeX: codeX, lineHeight: lineHeight, totalLines: lines.count)

        if source.isEmpty {
            drawString("Select a file to highlight", at: CGPoint(x: 20, y: 24), color: theme.textNSColor, font: Self.codeFont)
            return
        }

        let lineNumberColor = blend(theme.textNSColor, with: theme.backgroundNSColor, ratio: 0.5)
        for lineIndex in lines.indices {
            let y = Self.textTopPadding + CGFloat(lineIndex) * lineHeight
            let baseline = y + Self.codeFont.ascender
            let lineNumber = String(lineIndex + 1)
            let lineNumberWidthActual = NSString(string: lineNumber).size(withAttributes: attributes).width
            drawString(lineNumber, at: CGPoint(x: lineNumberWidth - Self.lineNumberPadding - lineNumberWidthActual, y: baseline), color: lineNumberColor, font: Self.codeFont)

            drawCodeLine(
                lines[lineIndex],
                tokens: highlightTokens(for: lineIndex),
                bracketTokens: bracketLine(lineIndex)?.tokens ?? [],
                x: codeX,
                baseline: baseline
            )
        }
    }

    private func drawGutter(lineNumberWidth: CGFloat) {
        blend(theme.backgroundNSColor, with: .white, ratio: 0.95).setFill()
        NSRect(x: 0, y: 0, width: lineNumberWidth, height: bounds.height).fill()
        blend(theme.backgroundNSColor, with: .white, ratio: 0.88).setStroke()
        let path = NSBezierPath()
        path.move(to: CGPoint(x: lineNumberWidth, y: 0))
        path.line(to: CGPoint(x: lineNumberWidth, y: bounds.height))
        path.stroke()
    }

    private func drawIndentGuides(codeX: CGFloat, lineHeight: CGFloat, totalLines: Int) {
        guard let indentGuides else { return }

        let guideColor = blend(theme.textNSColor, with: theme.backgroundNSColor, ratio: 0.35)
        guideColor.setStroke()
        let charWidth = NSString(string: " ").size(withAttributes: [.font: Self.codeFont]).width

        let path = NSBezierPath()
        path.lineWidth = 1
        path.setLineDash([2, 3], count: 2, phase: 0)

        for guide in indentGuides.guideLines {
            let innerStart = Int(guide.startLine) + 1
            let innerEnd = Int(guide.endLine) - 1
            guard innerStart <= innerEnd else { continue }

            let x = codeX + CGFloat(guide.column) * charWidth
            let y1 = Self.textTopPadding + CGFloat(innerStart) * lineHeight
            let y2 = Self.textTopPadding + CGFloat(min(innerEnd, max(totalLines - 1, 0))) * lineHeight + lineHeight
            path.move(to: CGPoint(x: x, y: y1))
            path.line(to: CGPoint(x: x, y: y2))
        }

        path.stroke()
    }

    private func drawCodeLine(_ lineText: String, tokens: ArraySlice<Token>, bracketTokens: [BracketToken], x: CGFloat, baseline: CGFloat) {
        let attributed = NSMutableAttributedString(
            string: lineText,
            attributes: [
                .font: Self.codeFont,
                .foregroundColor: theme.textNSColor,
            ]
        )
        let lineLengthUTF16 = (lineText as NSString).length

        for token in tokens {
            guard let range = nsRange(start: Int(token.start), end: Int(token.end), maxLength: lineLengthUTF16) else { continue }
            attributed.addAttributes(attributes(for: token.styleId), range: range)
        }

        for token in bracketTokens {
            guard let range = nsRange(start: Int(token.range.start.column), end: Int(token.range.end.column), maxLength: lineLengthUTF16) else { continue }
            attributed.addAttribute(.foregroundColor, value: bracketColor(for: token), range: range)
        }

        attributed.draw(at: CGPoint(x: x, y: baseline - Self.codeFont.ascender))
    }

    private func attributes(for styleId: UInt16) -> [NSAttributedString.Key: Any] {
        [
            .foregroundColor: theme.foreground(for: styleId),
            .font: Self.codeFont,
        ]
    }

    private func nsRange(start: Int, end: Int, maxLength: Int) -> NSRange? {
        let clampedStart = max(0, min(start, maxLength))
        let clampedEnd = max(clampedStart, min(end, maxLength))
        guard clampedEnd > clampedStart else { return nil }
        return NSRange(location: clampedStart, length: clampedEnd - clampedStart)
    }

    private func drawString(_ text: String, at point: CGPoint, color: NSColor, font: NSFont) {
        NSString(string: text).draw(
            at: CGPoint(x: point.x, y: point.y - font.ascender),
            withAttributes: [
                .font: font,
                .foregroundColor: color,
            ]
        )
    }

    private func highlightTokens(for line: Int) -> ArraySlice<Token> {
        guard let highlight else { return ArraySlice() }
        let relativeLine = line - Int(highlight.startLine)
        return highlight.tokensOfLine(relativeLine)
    }

    private func bracketLine(_ line: Int) -> LineBrackets? {
        guard let bracketPairs else { return nil }
        let index = line - Int(bracketPairs.startLine)
        guard bracketPairs.lines.indices.contains(index) else { return nil }
        return bracketPairs.lines[index]
    }

    private func bracketColor(for token: BracketToken) -> NSColor {
        if token.state == .unmatched {
            return Self.nsColor(argb: 0xFFFF6B6B)
        }
        let depth = Int(token.depth)
        let index = ((depth % Self.bracketPalette.count) + Self.bracketPalette.count) % Self.bracketPalette.count
        let color = Self.bracketPalette[index]
        return token.state == .unknown ? color.withAlphaComponent(0.68) : color
    }

    private func blend(_ first: NSColor, with second: NSColor, ratio: CGFloat) -> NSColor {
        guard let a = first.usingColorSpace(.deviceRGB), let b = second.usingColorSpace(.deviceRGB) else {
            return first
        }
        return NSColor(
            calibratedRed: a.redComponent * ratio + b.redComponent * (1 - ratio),
            green: a.greenComponent * ratio + b.greenComponent * (1 - ratio),
            blue: a.blueComponent * ratio + b.blueComponent * (1 - ratio),
            alpha: a.alphaComponent * ratio + b.alphaComponent * (1 - ratio)
        )
    }

    private static func nsColor(argb: UInt32) -> NSColor {
        let alpha = CGFloat((argb >> 24) & 0xFF) / 255.0
        let red = CGFloat((argb >> 16) & 0xFF) / 255.0
        let green = CGFloat((argb >> 8) & 0xFF) / 255.0
        let blue = CGFloat(argb & 0xFF) / 255.0
        return NSColor(calibratedRed: red, green: green, blue: blue, alpha: alpha)
    }

    private static func splitLines(_ source: String) -> [String] {
        source.isEmpty ? [] : source.components(separatedBy: "\n")
    }
}
