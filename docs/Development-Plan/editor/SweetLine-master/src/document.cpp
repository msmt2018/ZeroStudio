#include <algorithm>
#include "sweetline/document.h"
#include "sweetline/util.h"

namespace NS_SWEETLINE {

  namespace {
    /// Convert a column offset in the requested ColumnUnit to a UTF-8 byte offset within `text`.
    /// Clamps to `text.size()` and guarantees the returned offset lies on a valid UTF-8 boundary.
    inline size_t unitColToBytePos(std::string_view text, uint32_t col, ColumnUnit unit) {
      if (col == 0 || text.empty()) return 0;
      if (unit == ColumnUnit::UTF8_BYTES || Utf8Util::isPureAscii(text)) {
        return std::min<size_t>(col, text.size());
      }
      const unsigned char* p = reinterpret_cast<const unsigned char*>(text.data());
      uint32_t cur_col = 0;
      size_t i = 0;
      while (i < text.size() && cur_col < col) {
        unsigned char b = p[i];
        // Count only UTF-8 leading bytes (0xC0 mask != 0x80).
        if ((b & 0xC0U) != 0x80U) {
          cur_col += 1;
          // 4-byte UTF-8 sequences encode supplementary code points, which take 2 UTF-16 code units.
          if (unit == ColumnUnit::UTF16_CODE_UNITS && (b & 0xF8U) == 0xF0U) {
            cur_col += 1;
          }
        }
        ++i;
      }
      // Advance past any remaining continuation bytes of the last counted code point.
      while (i < text.size() && (p[i] & 0xC0U) == 0x80U) ++i;
      return i;
    }

    inline void appendLineEnding(U8String& out, LineEnding ending) {
      switch (ending) {
      case LineEnding::LF: out += '\n'; break;
      case LineEnding::CRLF: out += "\r\n"; break;
      case LineEnding::CR: out += '\r'; break;
      case LineEnding::NONE:
      default: break;
      }
    }
  } // namespace

  Document::Document(U8String uri, std::string_view initial_text) : m_uri_(std::move(uri)) {
    setText(initial_text);
  }

  uint8_t Document::lineEndingWidth(LineEnding ending) {
    switch (ending) {
    case LineEnding::LF:
    case LineEnding::CR:
      return 1;
    case LineEnding::CRLF:
      return 2;
    case LineEnding::NONE:
    default:
      return 0;
    }
  }

  void Document::splitIntoLines(std::string_view text, List<StoredLine>& out) {
    out.clear();
    if (text.empty()) return;
    out.reserve(std::max<size_t>(16, text.size() / 32));

    size_t start = 0;
    for (size_t i = 0; i < text.size(); ++i) {
      if (text[i] != '\n' && text[i] != '\r') continue;
      size_t end = i;
      LineEnding ending = LineEnding::LF;
      if (text[i] == '\r') {
        if (i + 1 < text.size() && text[i + 1] == '\n') {
          ending = LineEnding::CRLF;
          ++i;
        } else {
          ending = LineEnding::CR;
        }
      }
      out.push_back({U8String(text.data() + start, end - start), ending});
      start = i + 1;
    }

    // Preserve a trailing empty line with LineEnding::NONE whenever text ends with a newline so
    // line count and round-trip reconstruction match editor semantics.
    if (start < text.size()) {
      out.push_back({U8String(text.data() + start, text.size() - start), LineEnding::NONE});
    } else if (!text.empty() && (text.back() == '\n' || text.back() == '\r')) {
      out.push_back({"", LineEnding::NONE});
    }
  }

  void Document::setText(std::string_view text) {
    m_blocks_.clear();
    m_total_lines_ = 0;
    List<StoredLine> all;
    splitIntoLines(text, all);
    if (all.empty()) return;

    m_total_lines_ = static_cast<uint32_t>(all.size());
    m_blocks_.reserve((all.size() + kBlockMaxLines - 1) / kBlockMaxLines);
    size_t pos = 0;
    while (pos < all.size()) {
      size_t end = std::min(pos + kBlockMaxLines, all.size());
      Block blk;
      blk.start_line = static_cast<uint32_t>(pos);
      blk.lines.reserve(end - pos);
      for (size_t i = pos; i < end; ++i) {
        blk.lines.push_back(std::move(all[i]));
      }
      m_blocks_.push_back(std::move(blk));
      pos = end;
    }
  }

  U8String Document::getText() const {
    U8String result;
    for (const Block& blk : m_blocks_) {
      for (const StoredLine& line : blk.lines) {
        result += line.text;
        appendLineEnding(result, line.ending);
      }
    }
    return result;
  }

  uint32_t Document::lineCount() const {
    return m_total_lines_;
  }

  size_t Document::findBlockIndex(uint32_t line) const {
    // Blocks store monotonically increasing start_line values; upper_bound locates the first block
    // starting strictly after `line`, so the preceding block owns `line`.
    auto it = std::upper_bound(m_blocks_.begin(), m_blocks_.end(), line,
      [](uint32_t target, const Block& b) { return target < b.start_line; });
    if (it == m_blocks_.begin()) return 0;
    return static_cast<size_t>(std::distance(m_blocks_.begin(), it) - 1);
  }

  bool Document::readLine(uint32_t line, std::string_view& out_view, U8String&) const {
    if (line >= m_total_lines_ || m_blocks_.empty()) {
      return false;
    }
    const Block& blk = m_blocks_[findBlockIndex(line)];
    out_view = blk.lines[line - blk.start_line].text;
    return true;
  }

  std::string_view Document::lineText(uint32_t line) const {
    if (line >= m_total_lines_ || m_blocks_.empty()) {
      return {};
    }
    const Block& blk = m_blocks_[findBlockIndex(line)];
    return blk.lines[line - blk.start_line].text;
  }

  LineEnding Document::lineEnding(uint32_t line) const {
    if (line >= m_total_lines_ || m_blocks_.empty()) {
      return LineEnding::NONE;
    }
    const Block& blk = m_blocks_[findBlockIndex(line)];
    return blk.lines[line - blk.start_line].ending;
  }

  U8String Document::lineTextWithEnding(uint32_t line) const {
    if (line >= m_total_lines_ || m_blocks_.empty()) {
      return {};
    }
    const Block& blk = m_blocks_[findBlockIndex(line)];
    const StoredLine& sl = blk.lines[line - blk.start_line];
    U8String out = sl.text;
    appendLineEnding(out, sl.ending);
    return out;
  }

  void Document::recomputeBlockStartLines(size_t from_block) {
    if (m_blocks_.empty()) {
      m_total_lines_ = 0;
      return;
    }
    // Only O(N / kBlockMaxLines) integer additions are needed after a multi-line edit.
    uint32_t running = (from_block == 0)
      ? 0
      : (m_blocks_[from_block - 1].start_line + static_cast<uint32_t>(m_blocks_[from_block - 1].lines.size()));
    for (size_t i = from_block; i < m_blocks_.size(); ++i) {
      m_blocks_[i].start_line = running;
      running += static_cast<uint32_t>(m_blocks_[i].lines.size());
    }
    m_total_lines_ = running;
  }

  void Document::splitBlockIfNeeded(size_t block_idx) {
    if (block_idx >= m_blocks_.size() || m_blocks_[block_idx].lines.size() <= kBlockMaxLines) {
      return;
    }
    List<Block> extra;
    auto& lines = m_blocks_[block_idx].lines;
    size_t pos = kBlockMaxLines;
    while (pos < lines.size()) {
      size_t end = std::min(pos + kBlockMaxLines, lines.size());
      Block b;
      b.lines.reserve(end - pos);
      for (size_t i = pos; i < end; ++i) {
        b.lines.push_back(std::move(lines[i]));
      }
      extra.push_back(std::move(b));
      pos = end;
    }
    lines.resize(kBlockMaxLines);
    m_blocks_.insert(m_blocks_.begin() + static_cast<ptrdiff_t>(block_idx + 1),
                     std::make_move_iterator(extra.begin()), std::make_move_iterator(extra.end()));
  }

  void Document::mergeBlockIfNeeded(size_t block_idx) {
    if (block_idx >= m_blocks_.size() || m_blocks_[block_idx].lines.size() >= kBlockMinLines) {
      return;
    }
    if (block_idx + 1 < m_blocks_.size()
        && m_blocks_[block_idx].lines.size() + m_blocks_[block_idx + 1].lines.size() <= kBlockMaxLines) {
      auto& cur = m_blocks_[block_idx].lines;
      auto& nxt = m_blocks_[block_idx + 1].lines;
      cur.insert(cur.end(), std::make_move_iterator(nxt.begin()), std::make_move_iterator(nxt.end()));
      m_blocks_.erase(m_blocks_.begin() + static_cast<ptrdiff_t>(block_idx + 1));
    }
  }

  LineEdit Document::patch(const Range& range, std::string_view new_text, ColumnUnit column_unit) {
    List<StoredLine> new_lines;
    splitIntoLines(new_text, new_lines);

    if (m_total_lines_ == 0) {
      setText(new_text);
      uint32_t new_end = m_total_lines_ > 0 ? (m_total_lines_ - 1) : 0;
      return {0, 0, new_end};
    }

    const uint32_t start_line = std::min(range.start.line, m_total_lines_ - 1);
    const uint32_t end_line = std::min(std::max(range.end.line, start_line), m_total_lines_ - 1);

    const size_t first_blk_idx = findBlockIndex(start_line);
    const size_t last_blk_idx = findBlockIndex(end_line);
    const size_t first_off = start_line - m_blocks_[first_blk_idx].start_line;
    const size_t last_off = end_line - m_blocks_[last_blk_idx].start_line;

    StoredLine& first_sl = m_blocks_[first_blk_idx].lines[first_off];
    StoredLine& last_sl = m_blocks_[last_blk_idx].lines[last_off];

    const size_t start_byte = unitColToBytePos(first_sl.text, range.start.column, column_unit);
    const size_t end_byte = unitColToBytePos(last_sl.text, range.end.column, column_unit);

    // Fast path: single-line edit with no inserted newlines mutates the line string in place
    // without touching block boundaries or recomputing block start_line offsets.
    if (start_line == end_line && new_lines.size() <= 1) {
      if (new_lines.empty()) {
        first_sl.text.erase(start_byte, end_byte - start_byte);
      } else {
        first_sl.text.replace(start_byte, end_byte - start_byte, new_lines[0].text);
      }
      return {start_line, start_line, start_line};
    }

    // Splice untouched prefix of start_line and suffix+ending of end_line around new_lines.
    const U8String left_prefix = first_sl.text.substr(0, start_byte);
    const U8String right_suffix = last_sl.text.substr(end_byte);
    const LineEnding right_ending = last_sl.ending;

    List<StoredLine> replacement;
    if (new_lines.empty()) {
      replacement.push_back({left_prefix + right_suffix, right_ending});
    } else if (new_lines.size() == 1) {
      replacement.push_back({left_prefix + new_lines[0].text + right_suffix, right_ending});
    } else {
      replacement.reserve(new_lines.size());
      replacement.push_back({left_prefix + new_lines[0].text, new_lines[0].ending});
      for (size_t i = 1; i + 1 < new_lines.size(); ++i) {
        replacement.push_back(std::move(new_lines[i]));
      }
      replacement.push_back({new_lines.back().text + right_suffix, right_ending});
    }

    const uint32_t new_end_line = start_line + static_cast<uint32_t>(replacement.size()) - 1;

    if (first_blk_idx == last_blk_idx) {
      auto& vec = m_blocks_[first_blk_idx].lines;
      vec.erase(vec.begin() + static_cast<ptrdiff_t>(first_off), vec.begin() + static_cast<ptrdiff_t>(last_off + 1));
      vec.insert(vec.begin() + static_cast<ptrdiff_t>(first_off),
                 std::make_move_iterator(replacement.begin()), std::make_move_iterator(replacement.end()));
      splitBlockIfNeeded(first_blk_idx);
      mergeBlockIfNeeded(first_blk_idx);
      recomputeBlockStartLines(first_blk_idx);
    } else {
      // Multi-block splice: replace tail of first block, trim head of last block, drop strictly middle blocks.
      auto& first_vec = m_blocks_[first_blk_idx].lines;
      first_vec.resize(first_off);
      first_vec.insert(first_vec.end(), std::make_move_iterator(replacement.begin()),
                       std::make_move_iterator(replacement.end()));

      auto& last_vec = m_blocks_[last_blk_idx].lines;
      last_vec.erase(last_vec.begin(), last_vec.begin() + static_cast<ptrdiff_t>(last_off + 1));

      size_t erase_begin = first_blk_idx + 1;
      size_t erase_end = last_vec.empty() ? (last_blk_idx + 1) : last_blk_idx;
      if (erase_begin < erase_end) {
        m_blocks_.erase(m_blocks_.begin() + static_cast<ptrdiff_t>(erase_begin),
                        m_blocks_.begin() + static_cast<ptrdiff_t>(erase_end));
      }
      splitBlockIfNeeded(first_blk_idx);
      mergeBlockIfNeeded(first_blk_idx);
      recomputeBlockStartLines(first_blk_idx);
    }

    return {start_line, end_line, new_end_line};
  }

  LineEdit Document::insert(const Position& pos, std::string_view text, ColumnUnit column_unit) {
    return patch({pos, pos}, text, column_unit);
  }

  LineEdit Document::remove(const Range& range, ColumnUnit column_unit) {
    return patch(range, {}, column_unit);
  }

  LineEdit Document::append(std::string_view text) {
    if (m_total_lines_ == 0) {
      setText(text);
      uint32_t new_end = m_total_lines_ > 0 ? (m_total_lines_ - 1) : 0;
      return {0, 0, new_end};
    }
    const uint32_t last_line = m_total_lines_ - 1;
    if (text.empty()) {
      return {last_line, last_line, last_line};
    }
    // Appending at end_byte_col with UTF8_BYTES avoids UTF-8 scanning the tail line.
    const uint32_t end_byte_col = static_cast<uint32_t>(m_blocks_.back().lines.back().text.size());
    return patch({{last_line, end_byte_col}, {last_line, end_byte_col}}, text, ColumnUnit::UTF8_BYTES);
  }

} // namespace NS_SWEETLINE
