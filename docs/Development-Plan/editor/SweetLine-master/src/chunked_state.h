#ifndef SWEETLINE_CHUNKED_STATE_H
#define SWEETLINE_CHUNKED_STATE_H

#include <algorithm>
#include <cstdint>
#include <vector>
#include "sweetline/macro.h"

namespace NS_SWEETLINE {

  /// Chunked per-line state storage supporting O(1)/O(N/2048) line insertion/deletion
  /// and lazy allocation (only allocates chunks up to the analyzed frontier).
  class ChunkedStateTable {
  public:
    static constexpr uint32_t kChunkMaxLines = 2048;
    static constexpr uint32_t kChunkMinLines = 512;

    void reset(uint32_t total_lines = 0) {
      m_chunks_.clear();
      m_total_lines_ = total_lines;
      m_materialized_lines_ = 0;
      m_valid_frontier_ = 0;
      m_reusable_tail_start_ = 0;
      m_reusable_tail_end_ = 0;
      m_last_frontier_state_changed_ = false;
    }

    uint32_t totalLines() const { return m_total_lines_; }
    uint32_t validFrontier() const { return m_valid_frontier_; }
    uint32_t materializedLines() const { return m_materialized_lines_; }
    uint32_t reusableTailStart() const { return m_reusable_tail_start_; }
    uint32_t reusableTailEnd() const { return m_reusable_tail_end_; }

    void setTotalLines(uint32_t total_lines) {
      m_total_lines_ = total_lines;
      if (m_materialized_lines_ > total_lines) {
        truncateMaterialized(total_lines);
      }
      if (m_valid_frontier_ > total_lines) {
        m_valid_frontier_ = total_lines;
        m_last_frontier_state_changed_ = false;
      }
      if (m_reusable_tail_end_ > total_lines) {
        m_reusable_tail_end_ = total_lines;
      }
      if (m_reusable_tail_start_ > m_reusable_tail_end_) {
        m_reusable_tail_start_ = m_reusable_tail_end_;
      }
    }

    /// Get end_state/stack_id of line (returns 0 if beyond materialized region)
    uint32_t getState(uint32_t line) const {
      if (line >= m_materialized_lines_ || m_chunks_.empty()) {
        return 0;
      }
      size_t idx = findChunkIndex(line);
      const Chunk& chunk = m_chunks_[idx];
      return chunk.states[line - chunk.start_line];
    }

    /// Get entry state for line (0 for line 0, else end_state of line - 1)
    uint32_t getEntryState(uint32_t line) const {
      if (line == 0) {
        return 0;
      }
      return getState(line - 1);
    }

    /// Ensure materialized capacity up to inclusive_line and write end_state.
    /// Reports out_changed when either this line's end_state differs from its prior/default state
    /// or its entry_state differed due to a change on line - 1 (across budget slices as well).
    /// Returns true if the line was inside the reusable tail and converged with old state.
    bool writeStateAndCheckConvergence(uint32_t line, uint32_t new_state, bool& out_changed) {
      ensureMaterializedThrough(line);
      size_t idx = findChunkIndex(line);
      Chunk& chunk = m_chunks_[idx];
      uint32_t& slot = chunk.states[line - chunk.start_line];
      const bool in_reusable_tail = (line >= m_reusable_tail_start_ && line < m_reusable_tail_end_);
      const uint32_t old_state = slot;
      const bool end_changed = (old_state != new_state);
      out_changed = end_changed || m_last_frontier_state_changed_;
      slot = new_state;

      if (line + 1 > m_valid_frontier_) {
        m_valid_frontier_ = line + 1;
      }

      if (in_reusable_tail && !end_changed) {
        // Converged: entire reusable tail [line + 1, m_reusable_tail_end_) is mathematically identical.
        m_valid_frontier_ = std::max(m_valid_frontier_, m_reusable_tail_end_);
        m_reusable_tail_start_ = m_reusable_tail_end_;
        m_last_frontier_state_changed_ = false;
        return true;
      }

      m_last_frontier_state_changed_ = end_changed;
      if (m_valid_frontier_ >= m_reusable_tail_end_) {
        m_reusable_tail_start_ = m_reusable_tail_end_;
      }
      return false;
    }

    /// Adjust chunk topology for a single line edit: [start_line, old_end_line] -> [start_line, new_end_line]
    void applyLineEdit(uint32_t start_line, uint32_t old_end_line, uint32_t new_end_line, uint32_t new_total_lines) {
      const int64_t line_delta = static_cast<int64_t>(new_end_line) - static_cast<int64_t>(old_end_line);
      m_total_lines_ = new_total_lines;

      if (start_line >= m_materialized_lines_) {
        // Edit lies entirely past the materialized frontier — zero work!
        return;
      }

      const uint32_t old_tail_begin = old_end_line + 1;
      if (old_tail_begin >= m_materialized_lines_) {
        // No reusable tail beyond edit; truncate materialized lines to start_line
        truncateMaterialized(start_line);
        if (start_line <= m_valid_frontier_) {
          m_valid_frontier_ = start_line;
          m_last_frontier_state_changed_ = false;
        }
        m_reusable_tail_start_ = m_materialized_lines_;
        m_reusable_tail_end_ = m_materialized_lines_;
        return;
      }

      // There IS a reusable tail [old_tail_begin, m_materialized_lines_)
      // Adjust slot count inside the materialized region by line_delta at old_tail_begin
      if (line_delta > 0) {
        insertSlots(old_tail_begin, static_cast<uint32_t>(line_delta));
      } else if (line_delta < 0) {
        const uint32_t remove_count = static_cast<uint32_t>(-line_delta);
        const uint32_t remove_begin = old_tail_begin - remove_count;
        eraseSlots(remove_begin, remove_count);
      }

      if (m_materialized_lines_ > m_total_lines_) {
        truncateMaterialized(m_total_lines_);
      }

      const uint32_t new_tail_begin = static_cast<uint32_t>(
        std::max<int64_t>(0, static_cast<int64_t>(old_tail_begin) + line_delta));
      if (start_line <= m_valid_frontier_) {
        m_valid_frontier_ = start_line;
        m_last_frontier_state_changed_ = false;
      }
      m_reusable_tail_start_ = std::min(new_tail_begin, m_materialized_lines_);
      m_reusable_tail_end_ = m_materialized_lines_;
    }

  private:
    struct Chunk {
      uint32_t start_line {0};
      List<uint32_t> states;
    };

    List<Chunk> m_chunks_;
    uint32_t m_total_lines_ {0};
    uint32_t m_materialized_lines_ {0};
    uint32_t m_valid_frontier_ {0};
    uint32_t m_reusable_tail_start_ {0};
    uint32_t m_reusable_tail_end_ {0};
    bool m_last_frontier_state_changed_ {false};

    size_t findChunkIndex(uint32_t line) const {
      auto it = std::upper_bound(m_chunks_.begin(), m_chunks_.end(), line,
        [](uint32_t target, const Chunk& c) {
          return target < c.start_line;
        });
      if (it == m_chunks_.begin()) {
        return 0;
      }
      return static_cast<size_t>(std::distance(m_chunks_.begin(), it) - 1);
    }

    void recomputeStartLinesFrom(size_t from_chunk) {
      if (m_chunks_.empty()) {
        m_materialized_lines_ = 0;
        return;
      }
      uint32_t running = (from_chunk == 0)
        ? 0
        : (m_chunks_[from_chunk - 1].start_line + static_cast<uint32_t>(m_chunks_[from_chunk - 1].states.size()));
      for (size_t i = from_chunk; i < m_chunks_.size(); ++i) {
        m_chunks_[i].start_line = running;
        running += static_cast<uint32_t>(m_chunks_[i].states.size());
      }
      m_materialized_lines_ = running;
    }

    void ensureMaterializedThrough(uint32_t inclusive_line) {
      const uint32_t needed = inclusive_line + 1;
      if (needed <= m_materialized_lines_) {
        return;
      }
      uint32_t remaining = needed - m_materialized_lines_;
      while (remaining > 0) {
        if (m_chunks_.empty() || m_chunks_.back().states.size() >= kChunkMaxLines) {
          Chunk chunk;
          chunk.start_line = m_materialized_lines_;
          uint32_t take = std::min<uint32_t>(remaining, kChunkMaxLines);
          chunk.states.reserve(std::min<uint32_t>(kChunkMaxLines, std::max<uint32_t>(take, 64)));
          chunk.states.resize(take, 0);
          m_chunks_.push_back(std::move(chunk));
          m_materialized_lines_ += take;
          remaining -= take;
        } else {
          Chunk& back = m_chunks_.back();
          uint32_t avail = kChunkMaxLines - static_cast<uint32_t>(back.states.size());
          uint32_t take = std::min<uint32_t>(remaining, avail);
          back.states.resize(back.states.size() + take, 0);
          m_materialized_lines_ += take;
          remaining -= take;
        }
      }
    }

    void truncateMaterialized(uint32_t new_size) {
      if (new_size >= m_materialized_lines_) {
        return;
      }
      if (new_size == 0) {
        m_chunks_.clear();
        m_materialized_lines_ = 0;
        return;
      }
      size_t idx = findChunkIndex(new_size - 1);
      Chunk& chunk = m_chunks_[idx];
      chunk.states.resize(new_size - chunk.start_line);
      m_chunks_.resize(idx + 1);
      m_materialized_lines_ = new_size;
    }

    void insertSlots(uint32_t pos, uint32_t count) {
      if (count == 0) {
        return;
      }
      if (m_chunks_.empty()) {
        ensureMaterializedThrough(pos + count - 1);
        return;
      }
      size_t idx = (pos >= m_materialized_lines_) ? (m_chunks_.size() - 1) : findChunkIndex(pos);
      uint32_t offset = pos - m_chunks_[idx].start_line;
      if (count <= kChunkMaxLines && m_chunks_[idx].states.size() + count <= kChunkMaxLines * 2) {
        m_chunks_[idx].states.insert(
          m_chunks_[idx].states.begin() + static_cast<ptrdiff_t>(offset),
          count, 0);
        splitChunkIfNeeded(idx);
      } else {
        // Split current chunk at offset and insert full chunks in between
        Chunk right;
        if (offset < m_chunks_[idx].states.size()) {
          right.states.assign(
            m_chunks_[idx].states.begin() + static_cast<ptrdiff_t>(offset),
            m_chunks_[idx].states.end());
          m_chunks_[idx].states.resize(offset);
        }
        List<Chunk> inserted;
        uint32_t rem = count;
        while (rem > 0) {
          uint32_t take = std::min<uint32_t>(rem, kChunkMaxLines);
          Chunk c;
          c.states.assign(take, 0);
          inserted.push_back(std::move(c));
          rem -= take;
        }
        if (!right.states.empty()) {
          inserted.push_back(std::move(right));
        }
        m_chunks_.insert(
          m_chunks_.begin() + static_cast<ptrdiff_t>(idx + 1),
          std::make_move_iterator(inserted.begin()),
          std::make_move_iterator(inserted.end()));
      }
      recomputeStartLinesFrom(idx);
    }

    void eraseSlots(uint32_t pos, uint32_t count) {
      if (count == 0 || pos >= m_materialized_lines_ || m_chunks_.empty()) {
        return;
      }
      uint32_t end_pos = std::min(pos + count, m_materialized_lines_);
      size_t first_idx = findChunkIndex(pos);
      size_t last_idx = findChunkIndex(end_pos - 1);

      if (first_idx == last_idx) {
        Chunk& c = m_chunks_[first_idx];
        uint32_t off_b = pos - c.start_line;
        uint32_t off_e = end_pos - c.start_line;
        c.states.erase(
          c.states.begin() + static_cast<ptrdiff_t>(off_b),
          c.states.begin() + static_cast<ptrdiff_t>(off_e));
        if (c.states.empty()) {
          m_chunks_.erase(m_chunks_.begin() + static_cast<ptrdiff_t>(first_idx));
        } else {
          mergeChunkIfNeeded(first_idx);
        }
        recomputeStartLinesFrom(first_idx > 0 ? first_idx - 1 : 0);
        return;
      }

      // Trim first chunk tail
      Chunk& first = m_chunks_[first_idx];
      first.states.resize(pos - first.start_line);

      // Trim last chunk head
      Chunk& last = m_chunks_[last_idx];
      uint32_t keep_from = end_pos - last.start_line;
      if (keep_from >= last.states.size()) {
        last.states.clear();
      } else {
        last.states.erase(last.states.begin(), last.states.begin() + static_cast<ptrdiff_t>(keep_from));
      }

      // Erase completely covered middle chunks (and any now-empty boundary chunks)
      size_t erase_begin = first.states.empty() ? first_idx : first_idx + 1;
      size_t erase_end = last.states.empty() ? last_idx + 1 : last_idx;
      if (erase_begin < erase_end) {
        m_chunks_.erase(
          m_chunks_.begin() + static_cast<ptrdiff_t>(erase_begin),
          m_chunks_.begin() + static_cast<ptrdiff_t>(erase_end));
      }
      if (!m_chunks_.empty() && first_idx < m_chunks_.size()) {
        mergeChunkIfNeeded(first_idx);
      }
      recomputeStartLinesFrom(first_idx > 0 ? first_idx - 1 : 0);
    }

    void splitChunkIfNeeded(size_t idx) {
      if (idx >= m_chunks_.size() || m_chunks_[idx].states.size() <= kChunkMaxLines) {
        return;
      }
      List<Chunk> extra;
      Chunk& c = m_chunks_[idx];
      size_t pos = kChunkMaxLines;
      while (pos < c.states.size()) {
        size_t end = std::min(pos + kChunkMaxLines, c.states.size());
        Chunk next;
        next.states.assign(
          c.states.begin() + static_cast<ptrdiff_t>(pos),
          c.states.begin() + static_cast<ptrdiff_t>(end));
        extra.push_back(std::move(next));
        pos = end;
      }
      c.states.resize(kChunkMaxLines);
      m_chunks_.insert(
        m_chunks_.begin() + static_cast<ptrdiff_t>(idx + 1),
        std::make_move_iterator(extra.begin()),
        std::make_move_iterator(extra.end()));
    }

    void mergeChunkIfNeeded(size_t idx) {
      if (idx >= m_chunks_.size() || m_chunks_[idx].states.size() >= kChunkMinLines) {
        return;
      }
      if (idx + 1 < m_chunks_.size()
        && m_chunks_[idx].states.size() + m_chunks_[idx + 1].states.size() <= kChunkMaxLines) {
        auto& cur = m_chunks_[idx].states;
        auto& nxt = m_chunks_[idx + 1].states;
        cur.insert(cur.end(), nxt.begin(), nxt.end());
        m_chunks_.erase(m_chunks_.begin() + static_cast<ptrdiff_t>(idx + 1));
      }
    }
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_CHUNKED_STATE_H
