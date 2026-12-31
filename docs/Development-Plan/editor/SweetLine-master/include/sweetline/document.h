#ifndef SWEETLINE_DOCUMENT_H
#define SWEETLINE_DOCUMENT_H

#include <cstdint>
#include <string_view>
#include "sweetline/types.h"

namespace NS_SWEETLINE {

  /// Zero-copy external line provider interface implemented by host editors (e.g. PieceTree + mmap).
  class LineSource {
  public:
    virtual ~LineSource() = default;

    /// Return the total number of lines currently in the document.
    /// @return Total line count.
    virtual uint32_t lineCount() const = 0;

    /// Read the UTF-8 content of a single line, excluding trailing line endings (`\r`, `\n`).
    /// If the line is stored contiguously in host memory, assign @p out_view directly without touching @p scratch.
    /// If the line spans multiple storage pieces, assemble it into @p scratch and set @p out_view = @p scratch.
    /// @param line Zero-based line index to read.
    /// @param out_view Receives a view of the line text valid until the next readLine() call.
    /// @param scratch Caller-owned reusable buffer for non-contiguous lines.
    /// @return True if @p line is in range and @p out_view was populated; false if out of range.
    virtual bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const = 0;
  };

  /// Built-in chunked document implementing LineSource with O(1) local patches and preserved line endings.
  /// Stores lines in 1024-line blocks to avoid full-document shifts and per-edit metric rebuilds.
  class Document : public LineSource {
  public:
    /// Construct a document with an optional URI and initial UTF-8 text.
    /// @param uri Document URI or file name used for syntax routing.
    /// @param initial_text Initial UTF-8 content (LF, CRLF, and CR endings are preserved).
    explicit Document(U8String uri = "", std::string_view initial_text = {});
    ~Document() override = default;

    /// @return Document URI or file name.
    const U8String& uri() const { return m_uri_; }

    /// Replace the entire document content with new UTF-8 text.
    /// @param text New UTF-8 content.
    void setText(std::string_view text);

    /// Reconstruct the complete document text including all preserved line endings.
    /// @return Full UTF-8 text of the document.
    U8String getText() const;

    /// Return the total number of lines in the document.
    /// @return Total line count.
    uint32_t lineCount() const override;

    /// Read a line without copying (implements LineSource).
    /// @param line Zero-based line index.
    /// @param out_view Receives a string_view pointing directly into the stored line.
    /// @param scratch Unused by Document since each line is stored contiguously.
    /// @return True if @p line is valid; false if out of range.
    bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const override;

    /// Return a zero-copy view of the line text (excluding line endings).
    /// @param line Zero-based line index.
    /// @return View of the line text, or an empty view if @p line is out of range.
    std::string_view lineText(uint32_t line) const;

    /// Return the preserved line ending of a line.
    /// @param line Zero-based line index.
    /// @return LineEnding of the line, or LineEnding::NONE if out of range.
    LineEnding lineEnding(uint32_t line) const;

    /// Return the line text concatenated with its original line ending.
    /// @param line Zero-based line index.
    /// @return Line text plus ending, or an empty string if out of range.
    U8String lineTextWithEnding(uint32_t line) const;

    /// Return the width in bytes/characters of a LineEnding.
    /// @param ending Line ending enum value.
    /// @return 0 for NONE, 1 for LF or CR, 2 for CRLF.
    static uint8_t lineEndingWidth(LineEnding ending);

    /// Replace the text in `[range.start, range.end)` with @p new_text.
    /// @param range Half-open text range to replace.
    /// @param new_text Replacement UTF-8 text (may contain newlines).
    /// @param column_unit Column encoding of @p range coordinates.
    /// @return LineEdit describing the affected line topology for Analyzer::applyEdit.
    LineEdit patch(const Range& range, std::string_view new_text, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Insert UTF-8 text at @p pos.
    /// @param pos Insertion position.
    /// @param text UTF-8 text to insert.
    /// @param column_unit Column encoding of @p pos.
    /// @return LineEdit describing the affected line topology.
    LineEdit insert(const Position& pos, std::string_view text, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Delete the text in `[range.start, range.end)`.
    /// @param range Half-open text range to delete.
    /// @param column_unit Column encoding of @p range.
    /// @return LineEdit describing the affected line topology.
    LineEdit remove(const Range& range, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Append UTF-8 text to the end of the document.
    /// @param text UTF-8 text to append.
    /// @return LineEdit describing the affected line topology.
    LineEdit append(std::string_view text);

  private:
    static constexpr size_t kBlockMaxLines = 1024;
    static constexpr size_t kBlockMinLines = 256;

    struct StoredLine {
      U8String text;
      LineEnding ending {LineEnding::NONE};
    };

    struct Block {
      List<StoredLine> lines;
      uint32_t start_line {0};
    };

    U8String m_uri_;
    List<Block> m_blocks_;
    uint32_t m_total_lines_ {0};

    size_t findBlockIndex(uint32_t line) const;
    void recomputeBlockStartLines(size_t from_block);
    void splitBlockIfNeeded(size_t block_idx);
    void mergeBlockIfNeeded(size_t block_idx);
    static void splitIntoLines(std::string_view text, List<StoredLine>& out);
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_DOCUMENT_H
