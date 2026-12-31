import SweetLine
import SwiftUI
import UIKit

struct HighlightedCodeView: UIViewRepresentable {
    let source: String
    let highlight: HighlightResult?
    let stylePalette: StylePalette?
    let indentGuides: IndentGuideResult?
    let bracketPairs: BracketResult?
    let theme: HighlightTheme
    let onTextChange: (NSRange, String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onTextChange: onTextChange)
    }

    func makeUIView(context: Context) -> IndentGuideContainerView {
        let container = IndentGuideContainerView()
        let textView = container.textView
        textView.delegate = context.coordinator
        textView.isEditable = true
        textView.isSelectable = true
        textView.isScrollEnabled = true
        textView.alwaysBounceVertical = true
        textView.autocorrectionType = .no
        textView.autocapitalizationType = .none
        textView.smartQuotesType = .no
        textView.smartDashesType = .no
        textView.smartInsertDeleteType = .no
        textView.keyboardDismissMode = .interactive
        textView.textContainerInset = UIEdgeInsets(top: 10, left: 10, bottom: 14, right: 10)
        textView.textContainer.lineFragmentPadding = 0
        return container
    }

    func updateUIView(_ container: IndentGuideContainerView, context: Context) {
        let textView = container.textView
        context.coordinator.onTextChange = onTextChange
        context.coordinator.source = source

        textView.backgroundColor = theme.backgroundUIColor
        container.backgroundColor = theme.backgroundUIColor
        textView.indicatorStyle = theme.isDark ? .white : .black
        textView.keyboardAppearance = theme.isDark ? .dark : .light
        textView.typingAttributes = Self.baseAttributes(theme: theme, font: Self.codeFont)

        let selectedRange = textView.selectedRange
        let contentOffset = textView.contentOffset
        let attributedText = Self.attributedString(
            source: source,
            highlight: highlight,
            stylePalette: stylePalette,
            bracketPairs: bracketPairs,
            theme: theme
        )

        context.coordinator.isApplyingHighlight = true
        textView.attributedText = attributedText
        textView.selectedRange = Self.clamped(range: selectedRange, length: attributedText.length)
        textView.setContentOffset(contentOffset, animated: false)
        container.updateIndentGuides(source: source, indentGuides: indentGuides, theme: theme, font: Self.codeFont)
        context.coordinator.isApplyingHighlight = false
    }

    final class Coordinator: NSObject, UITextViewDelegate {
        var onTextChange: (NSRange, String) -> Void
        var source = ""
        var isApplyingHighlight = false
        private var pendingEdit: (range: NSRange, replacement: String)?

        init(onTextChange: @escaping (NSRange, String) -> Void) {
            self.onTextChange = onTextChange
        }

        func textView(_ textView: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
            guard !isApplyingHighlight else { return true }
            pendingEdit = (range, text)
            return true
        }

        func textViewDidChange(_ textView: UITextView) {
            guard !isApplyingHighlight else { return }
            if let edit = pendingEdit {
                pendingEdit = nil
                onTextChange(edit.range, edit.replacement)
            } else {
                onTextChange(NSRange(location: 0, length: (source as NSString).length), textView.text ?? "")
            }
        }
    }

    private static let codeFont = UIFont.monospacedSystemFont(ofSize: 14, weight: .regular)
    private static let bracketPalette: [UIColor] = [
        UIColor(argb: 0xFF7DD3FC),
        UIColor(argb: 0xFFF9A8D4),
        UIColor(argb: 0xFFFDE047),
        UIColor(argb: 0xFF86EFAC),
        UIColor(argb: 0xFFC4B5FD),
        UIColor(argb: 0xFFFDBA74),
    ]

    private static func attributedString(
        source: String,
        highlight: HighlightResult?,
        stylePalette: StylePalette?,
        bracketPairs: BracketResult?,
        theme: HighlightTheme
    ) -> NSAttributedString {
        let attributed = NSMutableAttributedString(
            string: source,
            attributes: baseAttributes(theme: theme, font: codeFont)
        )

        let lines = source.components(separatedBy: "\n")
        let lineStarts = utf16LineStarts(in: lines)

        if let highlight {
            for offset in highlight.lines.indices {
                let lineIndex = Int(highlight.startLine) + offset
                guard lines.indices.contains(lineIndex) else { continue }
                let lineLength = lines[lineIndex].utf16.count
                let lineStart = lineStarts[lineIndex]
                for token in highlight.tokensOfLine(offset) {
                    guard let range = nsRange(
                        lineStart: lineStart,
                        lineLength: lineLength,
                        startColumn: Int(token.start),
                        endColumn: Int(token.end)
                    ) else { continue }
                    attributed.addAttributes(attributes(for: token.styleId, palette: stylePalette, theme: theme), range: range)
                }
            }
        }

        if let bracketPairs {
            for offset in bracketPairs.lines.indices {
                let lineIndex = Int(bracketPairs.startLine) + offset
                guard lines.indices.contains(lineIndex) else { continue }
                let lineLength = lines[lineIndex].utf16.count
                let lineStart = lineStarts[lineIndex]
                for token in bracketPairs.lines[offset].tokens {
                    guard let range = nsRange(
                        lineStart: lineStart,
                        lineLength: lineLength,
                        startColumn: Int(token.range.start.column),
                        endColumn: Int(token.range.end.column)
                    ) else { continue }
                    attributed.addAttribute(.foregroundColor, value: bracketColor(for: token), range: range)
                }
            }
        }

        return attributed
    }

    private static func baseAttributes(theme: HighlightTheme, font: UIFont) -> [NSAttributedString.Key: Any] {
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineBreakMode = .byWordWrapping
        paragraph.lineSpacing = 1

        return [
            .font: font,
            .foregroundColor: theme.textUIColor,
            .paragraphStyle: paragraph,
        ]
    }

    private static func attributes(for styleId: UInt16, palette: StylePalette?, theme: HighlightTheme) -> [NSAttributedString.Key: Any] {
        let inlineStyle = palette?.style(for: styleId)
        var attributes: [NSAttributedString.Key: Any] = [
            .foregroundColor: theme.foreground(for: styleId, palette: palette),
            .font: font(for: inlineStyle),
        ]

        if let inlineStyle {
            if inlineStyle.background != 0 {
                attributes[.backgroundColor] = UIColor(argb: UInt32(bitPattern: inlineStyle.background))
            }
            if inlineStyle.isStrikethrough {
                attributes[.strikethroughStyle] = NSUnderlineStyle.single.rawValue
            }
        }

        return attributes
    }

    private static func font(for inlineStyle: Style?) -> UIFont {
        guard let inlineStyle else { return codeFont }

        var traits: UIFontDescriptor.SymbolicTraits = []
        if inlineStyle.isBold { traits.insert(.traitBold) }
        if inlineStyle.isItalic { traits.insert(.traitItalic) }
        guard !traits.isEmpty, let descriptor = codeFont.fontDescriptor.withSymbolicTraits(traits) else {
            return codeFont
        }
        return UIFont(descriptor: descriptor, size: codeFont.pointSize)
    }

    private static func bracketColor(for token: BracketToken) -> UIColor {
        if token.state == .unmatched {
            return UIColor(argb: 0xFFFF6B6B)
        }
        let depth = Int(token.depth)
        let index = ((depth % bracketPalette.count) + bracketPalette.count) % bracketPalette.count
        let color = bracketPalette[index]
        return token.state == .unknown ? color.withAlphaComponent(0.68) : color
    }

    private static func nsRange(lineStart: Int, lineLength: Int, startColumn: Int, endColumn: Int) -> NSRange? {
        let clampedStart = max(0, min(startColumn, lineLength))
        let clampedEnd = max(clampedStart, min(endColumn, lineLength))
        guard clampedEnd > clampedStart else { return nil }
        return NSRange(location: lineStart + clampedStart, length: clampedEnd - clampedStart)
    }

    private static func utf16LineStarts(in lines: [String]) -> [Int] {
        var starts: [Int] = []
        starts.reserveCapacity(lines.count)
        var offset = 0
        for line in lines {
            starts.append(offset)
            offset += line.utf16.count + 1
        }
        return starts
    }

    private static func clamped(range: NSRange, length: Int) -> NSRange {
        let location = min(max(range.location, 0), length)
        let upperBound = min(max(range.location + range.length, location), length)
        return NSRange(location: location, length: upperBound - location)
    }
}

final class IndentGuideContainerView: UIView {
    let textView = IndentGuideTextView()
    private let guideOverlay = IndentGuideOverlayView()

    override init(frame: CGRect) {
        super.init(frame: frame)
        configureViews()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        configureViews()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        textView.frame = bounds
        guideOverlay.frame = bounds
        bringSubviewToFront(guideOverlay)
        guideOverlay.refresh()
    }

    func updateIndentGuides(source: String, indentGuides: IndentGuideResult?, theme: HighlightTheme, font: UIFont) {
        guideOverlay.source = source
        guideOverlay.indentGuides = indentGuides
        guideOverlay.theme = theme
        guideOverlay.font = font
        guideOverlay.refresh()
    }

    private func configureViews() {
        textView.backgroundColor = .clear
        textView.onViewportChange = { [weak self] in
            self?.guideOverlay.refresh()
        }

        guideOverlay.isUserInteractionEnabled = false
        guideOverlay.textView = textView

        addSubview(textView)
        addSubview(guideOverlay)
    }
}

final class IndentGuideTextView: UITextView {
    var onViewportChange: (() -> Void)?

    override var contentOffset: CGPoint {
        didSet {
            onViewportChange?()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        onViewportChange?()
    }
}

private final class IndentGuideOverlayView: UIView {
    private let shapeLayer = CAShapeLayer()
    weak var textView: UITextView?
    var source = "" { didSet { refresh() } }
    var indentGuides: IndentGuideResult? { didSet { refresh() } }
    var theme = HighlightTheme.sweetLineDark() { didSet { refresh() } }
    var font = UIFont.monospacedSystemFont(ofSize: 14, weight: .regular) { didSet { refresh() } }

    override init(frame: CGRect) {
        super.init(frame: frame)
        configureShapeLayer()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        configureShapeLayer()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        shapeLayer.frame = bounds
        updatePath()
    }

    func refresh() {
        setNeedsLayout()
        updatePath()
    }

    private func updatePath() {
        guard let textView, let indentGuides, !indentGuides.guideLines.isEmpty else {
            shapeLayer.path = nil
            return
        }
        guard bounds.width > 0, bounds.height > 0 else {
            shapeLayer.path = nil
            return
        }

        let lines = source.components(separatedBy: "\n")
        let lineStarts = Self.utf16LineStarts(in: lines)
        guard !lineStarts.isEmpty else {
            shapeLayer.path = nil
            return
        }

        textView.layoutManager.ensureLayout(for: textView.textContainer)

        let path = UIBezierPath()
        let guideColor = theme.textUIColor.blended(with: theme.backgroundUIColor, ratio: 0.35)
        let charWidth = NSString(string: " ").size(withAttributes: [.font: font]).width
        let contentOffset = textView.contentOffset
        let codeX = textView.textContainerInset.left + textView.textContainer.lineFragmentPadding
        let maxLine = lineStarts.count - 1

        for guide in indentGuides.guideLines {
            let startLine = Int(guide.startLine)
            let endLine = Int(guide.endLine)
            let firstLine = max(0, guide.continuesBefore ? startLine : startLine + 1)
            let lastLine = min(maxLine, guide.continuesAfter ? endLine : endLine - 1)
            guard firstLine <= lastLine else { continue }
            guard let startFrame = lineFrame(line: firstLine, lineStarts: lineStarts, textView: textView),
                  let endFrame = lineFrame(line: lastLine, lineStarts: lineStarts, textView: textView) else {
                continue
            }

            let x = codeX + CGFloat(guide.column) * charWidth - contentOffset.x
            path.move(to: CGPoint(x: x, y: startFrame.minY))
            path.addLine(to: CGPoint(x: x, y: endFrame.maxY))

            for branch in guide.branches where Int(branch.line) >= firstLine && Int(branch.line) <= lastLine {
                guard let branchFrame = lineFrame(line: Int(branch.line), lineStarts: lineStarts, textView: textView) else {
                    continue
                }
                let branchX = codeX + CGFloat(branch.column) * charWidth - contentOffset.x
                let branchY = branchFrame.midY
                path.move(to: CGPoint(x: min(x, branchX), y: branchY))
                path.addLine(to: CGPoint(x: max(x, branchX), y: branchY))
            }
        }

        let displayScale = traitCollection.displayScale > 0 ? traitCollection.displayScale : 1
        shapeLayer.strokeColor = guideColor.cgColor
        shapeLayer.lineDashPattern = [2, 3]
        shapeLayer.lineWidth = 1 / displayScale
        shapeLayer.path = path.cgPath
    }

    private func configureShapeLayer() {
        isOpaque = false
        backgroundColor = .clear
        layer.zPosition = 1
        shapeLayer.fillColor = nil
        shapeLayer.lineCap = .round
        shapeLayer.zPosition = 1
        layer.addSublayer(shapeLayer)
    }

    private func lineFrame(line: Int, lineStarts: [Int], textView: UITextView) -> CGRect? {
        guard lineStarts.indices.contains(line) else { return nil }

        let layoutManager = textView.layoutManager
        let textStorageLength = textView.textStorage.length
        guard textStorageLength > 0 else { return nil }

        let characterIndex = min(lineStarts[line], textStorageLength - 1)
        let glyphRange = layoutManager.glyphRange(
            forCharacterRange: NSRange(location: characterIndex, length: 1),
            actualCharacterRange: nil
        )
        guard glyphRange.location != NSNotFound else { return nil }

        let fragment = layoutManager.lineFragmentRect(forGlyphAt: glyphRange.location, effectiveRange: nil)
        return fragment.offsetBy(
            dx: textView.textContainerInset.left - textView.contentOffset.x,
            dy: textView.textContainerInset.top - textView.contentOffset.y
        )
    }


    private static func utf16LineStarts(in lines: [String]) -> [Int] {
        var starts: [Int] = []
        starts.reserveCapacity(lines.count)
        var offset = 0
        for line in lines {
            starts.append(offset)
            offset += line.utf16.count + 1
        }
        return starts
    }
}

private extension UIColor {
    convenience init(argb: UInt32) {
        let alpha = CGFloat((argb >> 24) & 0xFF) / 255.0
        let red = CGFloat((argb >> 16) & 0xFF) / 255.0
        let green = CGFloat((argb >> 8) & 0xFF) / 255.0
        let blue = CGFloat(argb & 0xFF) / 255.0
        self.init(red: red, green: green, blue: blue, alpha: alpha)
    }

    func blended(with other: UIColor, ratio: CGFloat) -> UIColor {
        var firstRed: CGFloat = 0
        var firstGreen: CGFloat = 0
        var firstBlue: CGFloat = 0
        var firstAlpha: CGFloat = 0
        var secondRed: CGFloat = 0
        var secondGreen: CGFloat = 0
        var secondBlue: CGFloat = 0
        var secondAlpha: CGFloat = 0

        getRed(&firstRed, green: &firstGreen, blue: &firstBlue, alpha: &firstAlpha)
        other.getRed(&secondRed, green: &secondGreen, blue: &secondBlue, alpha: &secondAlpha)

        return UIColor(
            red: firstRed * ratio + secondRed * (1 - ratio),
            green: firstGreen * ratio + secondGreen * (1 - ratio),
            blue: firstBlue * ratio + secondBlue * (1 - ratio),
            alpha: firstAlpha * ratio + secondAlpha * (1 - ratio)
        )
    }
}
