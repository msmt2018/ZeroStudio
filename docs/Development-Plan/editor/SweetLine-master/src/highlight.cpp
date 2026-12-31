#include <algorithm>
#include <cstring>
#include "internal_highlight.h"
#include "sweetline/util.h"

namespace NS_SWEETLINE {

  namespace {
    /// Thread-local pool of reusable OnigRegion + OnigMatchParam objects to avoid per-token heap churn
    class ThreadOnigScratch {
    public:
      struct RegionLease {
        ThreadOnigScratch* pool {nullptr};
        OnigRegion* region {nullptr};
        bool heap_owned {false};

        RegionLease(ThreadOnigScratch* p, OnigRegion* r, bool owned) noexcept
          : pool(p), region(r), heap_owned(owned) {}

        ~RegionLease() {
          if (heap_owned && region != nullptr) {
            onig_region_free(region, 1);
          } else if (pool != nullptr) {
            pool->releaseRegion();
          }
        }
        RegionLease(const RegionLease&) = delete;
        RegionLease& operator=(const RegionLease&) = delete;
      };

      ThreadOnigScratch() {
        for (size_t i = 0; i < kPoolDepth; ++i) {
          onig_region_init(&regions_[i]);
        }
      }

      ~ThreadOnigScratch() {
        for (size_t i = 0; i < kPoolDepth; ++i) {
          onig_region_free(&regions_[i], 0);
        }
        if (match_param_ != nullptr) {
          onig_free_match_param(match_param_);
          match_param_ = nullptr;
        }
      }

      RegionLease acquireRegion() {
        if (depth_ < kPoolDepth) {
          OnigRegion* r = &regions_[depth_++];
          return {this, r, false};
        }
        return {nullptr, onig_region_new(), true};
      }

      void releaseRegion() {
        if (depth_ > 0) {
          --depth_;
        }
      }

      OnigMatchParam* getMatchParam(uint64_t retry_limit) {
        if (retry_limit == 0) {
          return nullptr;
        }
        if (match_param_ == nullptr) {
          match_param_ = onig_new_match_param();
          onig_initialize_match_param(match_param_);
        }
        if (cached_retry_limit_ != retry_limit) {
          onig_set_retry_limit_in_match_of_match_param(match_param_, static_cast<unsigned long>(retry_limit));
          cached_retry_limit_ = retry_limit;
        }
        return match_param_;
      }

      static ThreadOnigScratch& instance() {
        static thread_local ThreadOnigScratch scratch;
        return scratch;
      }

    private:
      static constexpr size_t kPoolDepth = 8;
      OnigRegion regions_[kPoolDepth] {};
      size_t depth_ {0};
      OnigMatchParam* match_param_ {nullptr};
      uint64_t cached_retry_limit_ {0};
    };

    inline size_t advanceOneUtf8Char(std::string_view text, size_t byte_pos) {
      if (byte_pos >= text.size()) {
        return text.size();
      }
      unsigned char b = static_cast<unsigned char>(text[byte_pos]);
      size_t step = 1;
      if ((b & 0x80U) == 0) {
        step = 1;
      } else if ((b & 0xE0U) == 0xC0U) {
        step = 2;
      } else if ((b & 0xF0U) == 0xE0U) {
        step = 3;
      } else if ((b & 0xF8U) == 0xF0U) {
        step = 4;
      }
      size_t next = byte_pos + step;
      return next <= text.size() ? next : text.size();
    }

    inline int runOnigSearch(OnigRegex regex, std::string_view text, size_t start_byte_pos,
                             OnigRegion* region, uint64_t retry_limit) {
      const OnigUChar* str = reinterpret_cast<const OnigUChar*>(text.data());
      const OnigUChar* end = str + text.size();
      const OnigUChar* start = str + start_byte_pos;
      if (retry_limit > 0) {
        OnigMatchParam* mp = ThreadOnigScratch::instance().getMatchParam(retry_limit);
        return onig_search_with_param(regex, str, end, start, end, region, ONIG_OPTION_NONE, mp);
      }
      return onig_search(regex, str, end, start, end, region, ONIG_OPTION_NONE);
    }

    inline int runOnigMatch(OnigRegex regex, std::string_view text, size_t at_byte_pos,
                            OnigRegion* region, uint64_t retry_limit) {
      const OnigUChar* str = reinterpret_cast<const OnigUChar*>(text.data());
      const OnigUChar* end = str + text.size();
      const OnigUChar* at = str + at_byte_pos;
      if (retry_limit > 0) {
        OnigMatchParam* mp = ThreadOnigScratch::instance().getMatchParam(retry_limit);
        return onig_match_with_param(regex, str, end, at, region, ONIG_OPTION_NONE, mp);
      }
      return onig_match(regex, str, end, at, region, ONIG_OPTION_NONE);
    }

    inline bool isAsciiWordByteFast(unsigned char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    // Single pass builds a 128-bit ASCII presence mask and checks whether the line is pure ASCII,
    // allowing rules with mandatory ASCII characters to be rejected in O(1) and bypassing UTF-8 column scans.
    inline bool computeLineAsciiBits(std::string_view text, uint64_t out_bits[2]) {
      out_bits[0] = 0;
      out_bits[1] = 0;
      const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());
      const size_t len = text.size();
      unsigned char high_or = 0;
      for (size_t i = 0; i < len; ++i) {
        unsigned char b = raw[i];
        high_or |= b;
        if (b < 128) {
          out_bits[b >> 6] |= (1ULL << (b & 63));
        }
      }
      return high_or < 128;
    }

    /// SIMD/memchr-accelerated scan for delimited closing token `end_tok`, respecting optional `esc_tok`.
    inline size_t scanDelimitedEnd(std::string_view text, size_t pos, const U8String& end_tok, const U8String& esc_tok) {
      const size_t len = text.size();
      const size_t elen = end_tok.size();
      if (elen == 0 || pos + elen > len) {
        return std::string_view::npos;
      }
      const char* data = text.data();
      const unsigned char end0 = static_cast<unsigned char>(end_tok[0]);

      if (esc_tok.empty()) {
        const char* cur = data + pos;
        const char* limit = data + len - elen + 1;
        while (cur < limit) {
          const void* found = std::memchr(cur, end0, static_cast<size_t>(limit - cur));
          if (found == nullptr) return std::string_view::npos;
          const char* p = static_cast<const char*>(found);
          if (elen == 1 || std::memcmp(p + 1, end_tok.data() + 1, elen - 1) == 0) {
            return static_cast<size_t>(p - data);
          }
          cur = p + 1;
        }
        return std::string_view::npos;
      }

      const unsigned char esc0 = static_cast<unsigned char>(esc_tok[0]);
      const size_t sclen = esc_tok.size();
      size_t i = pos;
      while (i < len) {
        unsigned char c = static_cast<unsigned char>(data[i]);
        if (c == esc0 && i + sclen <= len
            && (sclen == 1 || std::memcmp(data + i + 1, esc_tok.data() + 1, sclen - 1) == 0)) {
          i += sclen;
          if (i < len) {
            i = advanceOneUtf8Char(text, i);
          }
          continue;
        }
        if (c == end0 && i + elen <= len
            && (elen == 1 || std::memcmp(data + i + 1, end_tok.data() + 1, elen - 1) == 0)) {
          return i;
        }
        ++i;
      }
      return std::string_view::npos;
    }

    // Evaluate a single non-DELIMITED TokenRule anchored at `pos` using tiered fast paths:
    // line-start/ASCII-mask/prefix/word-boundary guards -> EXACT_LITERAL / KEYWORD_TABLE / TOKEN_DFA -> Oniguruma.
    inline bool runSingleRuleAt(const TokenRule& tr, std::string_view text, size_t pos, bool is_pure_ascii,
                                size_t ascii_word_end, const uint64_t line_bits[2], OnigRegion* region,
                                uint64_t retry_limit, int32_t& out_style_id, size_t& out_end_byte,
                                bool& out_used_onig_groups) {
      if (tr.needs_line_start && pos != 0) {
        return false;
      }
      if ((line_bits[0] & tr.req_ascii[0]) != tr.req_ascii[0]
          || (line_bits[1] & tr.req_ascii[1]) != tr.req_ascii[1]) {
        return false;
      }
      const size_t len = text.size();
      const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());

      if (!tr.literal_prefix.empty()) {
        const size_t lp = tr.literal_prefix.size();
        if (pos + lp > len) return false;
        if (lp > 1 && std::memcmp(text.data() + pos + 1, tr.literal_prefix.data() + 1, lp - 1) != 0) {
          return false;
        }
      }
      if (tr.needs_word_start && is_pure_ascii) {
        const bool prev_w = (pos > 0) && isAsciiWordByteFast(raw[pos - 1]);
        const bool cur_w = isAsciiWordByteFast(raw[pos]);
        if (prev_w == cur_w) {
          return false;
        }
      }
      if (tr.has_ident_prefix && is_pure_ascii) {
        const size_t wend = ascii_word_end;
        if (tr.ident_follow_require_space) {
          if (wend >= len || (raw[wend] != ' ' && raw[wend] != '\t' && raw[wend] != '\f')) {
            return false;
          }
        } else if (tr.ident_follow_char != '\0') {
          size_t chk = wend;
          if (tr.ident_follow_allow_space) {
            while (chk < len && (raw[chk] == ' ' || raw[chk] == '\t' || raw[chk] == '\f')) ++chk;
          }
          if (chk >= len || raw[chk] != static_cast<unsigned char>(tr.ident_follow_char)) {
            return false;
          }
        }
      }

      switch (tr.exec_kind) {
      case FastExecKind::EXACT_LITERAL:
        out_end_byte = pos + tr.literal_prefix.size();
        out_style_id = tr.fast_style_id;
        out_used_onig_groups = false;
        return true;

      case FastExecKind::KEYWORD_TABLE: {
        const bool enforce_bailout = (tr.kind == TokenRuleKind::REGEX);
        int32_t sid = 0;
        int32_t mlen = tr.keyword_table->matchAt(text, pos, enforce_bailout, sid);
        if (mlen > 0) {
          out_end_byte = pos + static_cast<size_t>(mlen);
          out_style_id = sid;
          out_used_onig_groups = false;
          return true;
        }
        if (mlen == 0) {
          return false;
        }
        break;
      }

      case FastExecKind::TOKEN_DFA: {
        int32_t mlen = tr.token_dfa->matchAt(text, pos);
        if (mlen >= 0) {
          out_end_byte = pos + static_cast<size_t>(mlen);
          out_style_id = tr.fast_style_id;
          out_used_onig_groups = false;
          return true;
        }
        if (mlen == TokenDfa::kNoMatch) {
          return false;
        }
        break;
      }

      case FastExecKind::ANY_SINGLE_CHAR:
        out_end_byte = advanceOneUtf8Char(text, pos);
        out_style_id = tr.fast_style_id;
        out_used_onig_groups = false;
        return true;

      case FastExecKind::DELIMITED:
        return false;

      case FastExecKind::ONIG_ANCHORED:
      default:
        break;
      }

      if (tr.single_regex == nullptr) {
        return false;
      }
      int ret = runOnigMatch(tr.single_regex, text, pos, region, retry_limit);
      if (ret < 0) {
        return false;
      }
      out_end_byte = pos + static_cast<size_t>(ret);
      out_style_id = tr.getGroupStyleId(0);
      out_used_onig_groups = (tr.group_count > 0 || tr.has_sub_states);
      return true;
    }
  } // namespace

  void LineHighlightAnalyzer::LineCursor::init(std::string_view sv, ColumnUnit col_unit) {
    text = sv;
    unit = col_unit;
    byte_pos = 0;
    col_pos = 0;
    fast_byte_eq_col = (col_unit == ColumnUnit::UTF8_BYTES) || Utf8Util::isPureAscii(sv);
  }

  size_t LineHighlightAnalyzer::LineCursor::byteToCol(size_t target_byte) {
    if (fast_byte_eq_col) {
      return target_byte;
    }
    if (unit == ColumnUnit::UTF16_CODE_UNITS) {
      return Utf8Util::advanceUtf16Units(text, byte_pos, col_pos, target_byte);
    }
    return Utf8Util::advanceCodepoints(text, byte_pos, col_pos, target_byte);
  }

  size_t LineHighlightAnalyzer::LineCursor::byteToColFrom(size_t base_byte, size_t base_col, size_t target_byte) const {
    if (fast_byte_eq_col) {
      return target_byte;
    }
    size_t b = base_byte;
    size_t c = base_col;
    if (unit == ColumnUnit::UTF16_CODE_UNITS) {
      return Utf8Util::advanceUtf16Units(text, b, c, target_byte);
    }
    return Utf8Util::advanceCodepoints(text, b, c, target_byte);
  }

  LineHighlightAnalyzer::LineHighlightAnalyzer(SharedPtr<const SyntaxRule> rule, uint32_t max_line_bytes,
                                               uint64_t regex_retry_limit)
    : m_rule_(std::move(rule)), m_max_line_bytes_(max_line_bytes), m_regex_retry_limit_(regex_retry_limit) {
  }

  void LineHighlightAnalyzer::emitDelimitedBody(std::string_view scan_text, size_t body_start_byte, size_t body_end_byte,
                                                int32_t delim_style_id, int32_t inner_state_id, LineCursor& cursor,
                                                List<CaptureGroupMatch>& out_spans) const {
    if (body_end_byte <= body_start_byte) return;
    const size_t body_start_col = cursor.byteToCol(body_start_byte);
    const size_t body_end_col = cursor.byteToCol(body_end_byte);
    const size_t body_len_cols = body_end_col - body_start_col;
    if (body_len_cols == 0) return;

    if (inner_state_id < 0 || !m_rule_->containsRule(inner_state_id)) {
      out_spans.push_back({0, delim_style_id, body_start_col, body_len_cols});
      return;
    }

    // If the delimited span has an innerState (e.g. string escapes/interpolation), run sub-state expansion
    // only when a trigger byte of innerState actually exists in the body; otherwise emit one merged span.
    const StateRule& inner_sr = m_rule_->getStateRule(inner_state_id);
    std::string_view body_view(scan_text.data() + body_start_byte, body_end_byte - body_start_byte);
    if (inner_sr.use_fast_dispatch) {
      const uint8_t* trig = inner_sr.has_bulk_fallback ? inner_sr.bulk_stop_mask : inner_sr.any_rule_first_mask;
      if (!containsAnyByteInMask(body_view, trig)) {
        const int32_t sid = inner_sr.has_bulk_fallback ? inner_sr.bulk_fallback_style_id : delim_style_id;
        out_spans.push_back({0, sid, body_start_col, body_len_cols});
        return;
      }
    }

    List<CaptureGroupMatch> inner_spans;
    expandSubStateMatches(body_view, inner_state_id, body_start_col, 0, cursor.unit, inner_spans);
    if (inner_spans.empty()) {
      out_spans.push_back({0, delim_style_id, body_start_col, body_len_cols});
      return;
    }
    size_t cur_col = body_start_col;
    for (const CaptureGroupMatch& gm : inner_spans) {
      if (gm.start > cur_col) {
        out_spans.push_back({0, delim_style_id, cur_col, gm.start - cur_col});
      }
      out_spans.push_back(gm);
      if (gm.start + gm.length > cur_col) {
        cur_col = gm.start + gm.length;
      }
    }
    if (cur_col < body_end_col) {
      out_spans.push_back({0, delim_style_id, cur_col, body_end_col - cur_col});
    }
  }

  void LineHighlightAnalyzer::analyzeLine(std::string_view text, int32_t start_state, ColumnUnit unit,
                                          List<Token>& out_tokens, int32_t& out_end_state, bool& out_truncated) const {
    out_truncated = false;
    if (text.empty() || m_rule_ == nullptr) {
      out_end_state = start_state;
      return;
    }

    // Truncate pathological single lines at a valid UTF-8 codepoint boundary so regexes stay strictly O(L).
    std::string_view scan_text = text;
    if (m_max_line_bytes_ > 0 && text.size() > m_max_line_bytes_) {
      scan_text = text.substr(0, Utf8Util::alignToUtf8Boundary(text, m_max_line_bytes_));
      out_truncated = true;
    }

    uint64_t line_bits[2];
    const bool is_pure_ascii = computeLineAsciiBits(scan_text, line_bits);

    LineCursor cursor;
    cursor.text = scan_text;
    cursor.unit = unit;
    cursor.byte_pos = 0;
    cursor.col_pos = 0;
    cursor.fast_byte_eq_col = (unit == ColumnUnit::UTF8_BYTES) || is_pure_ascii;

    auto region_lease = ThreadOnigScratch::instance().acquireRegion();
    OnigRegion* region = region_lease.region;

    const size_t base_token_idx = out_tokens.size();
    auto pushToken = [&](uint32_t col, uint32_t len, int32_t style_id) {
      if (len == 0) return;
      uint16_t sid = static_cast<uint16_t>(style_id > 0 ? style_id : 0);
      if (out_tokens.size() > base_token_idx) {
        Token& last = out_tokens.back();
        if (last.start + last.length == col && last.style_id == sid) {
          last.length += len;
          return;
        }
      }
      out_tokens.push_back(Token{col, len, sid, 0});
    };

    const unsigned char* raw = reinterpret_cast<const unsigned char*>(scan_text.data());
    const size_t len = scan_text.size();

    size_t current_byte_pos = 0;
    size_t ascii_word_end = 0;
    int32_t current_state = start_state;
    bool had_zero_width = false;
    MatchResult match_result;
    List<CaptureGroupMatch> delim_spans;

    int32_t cached_top_state = -1;
    const StateRule* cached_sr = nullptr;

    while (current_byte_pos < len) {
      const int32_t top_state = m_rule_->resolveTopState(current_state);
      if (top_state != cached_top_state) {
        if (!m_rule_->containsRule(top_state)) break;
        cached_sr = &m_rule_->getStateRule(top_state);
        cached_top_state = top_state;
      }
      const StateRule& sr = *cached_sr;

      if (sr.is_delim_continuation) {
        const DelimitedSpec& ds = sr.delim_cont_spec;
        size_t found = scanDelimitedEnd(scan_text, current_byte_pos, ds.end, ds.escape);
        size_t body_end = (found == std::string_view::npos) ? len : found;
        delim_spans.clear();
        emitDelimitedBody(scan_text, current_byte_pos, body_end, ds.style_id, ds.inner_state, cursor, delim_spans);
        for (const CaptureGroupMatch& gm : delim_spans) {
          pushToken(static_cast<uint32_t>(gm.start), static_cast<uint32_t>(gm.length), gm.style);
        }
        if (found == std::string_view::npos) {
          current_byte_pos = len;
          break;
        }
        size_t close_end = found + ds.end.size();
        size_t c_start = cursor.byteToCol(found);
        size_t c_end = cursor.byteToCol(close_end);
        pushToken(static_cast<uint32_t>(c_start), static_cast<uint32_t>(c_end - c_start), ds.style_id);
        current_byte_pos = close_end;
        current_state = m_rule_->applyStateTransition(current_state, -1, -1, 1);
        had_zero_width = false;
        continue;
      }

      if (!sr.use_fast_dispatch) {
        size_t match_end_byte = current_byte_pos;
        const bool matched = matchAtBytePosition(scan_text, current_byte_pos, top_state,
                                                 region, cursor, match_result, match_end_byte);
        if (!matched) {
          if (!sr.has_g_anchor) break;
          current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
          had_zero_width = false;
          continue;
        }
        if (match_result.length == 0) {
          if (had_zero_width) {
            current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
            had_zero_width = false;
            continue;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
        }
        if (match_result.length > 0) {
          if (match_result.capture_groups.empty()) {
            pushToken(static_cast<uint32_t>(match_result.start),
                      static_cast<uint32_t>(match_result.length), match_result.style);
          } else {
            for (const CaptureGroupMatch& gm : match_result.capture_groups) {
              pushToken(static_cast<uint32_t>(gm.start),
                        static_cast<uint32_t>(gm.length), gm.style);
            }
          }
        }
        current_byte_pos = match_end_byte;
        if (match_result.goto_state >= 0 || match_result.push_state >= 0 || match_result.pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, match_result.goto_state,
                                                        match_result.push_state, match_result.pop_count);
        }
        continue;
      }

      const unsigned char ch = raw[current_byte_pos];
      if (sr.has_bulk_fallback) {
        if (!sr.bulk_stop_mask[ch]) {
          size_t run_end = current_byte_pos + 1;
          while (run_end < len && !sr.bulk_stop_mask[raw[run_end]]) ++run_end;
          const size_t sc = cursor.byteToCol(current_byte_pos);
          const size_t ec = cursor.byteToCol(run_end);
          pushToken(static_cast<uint32_t>(sc), static_cast<uint32_t>(ec - sc), sr.bulk_fallback_style_id);
          current_byte_pos = run_end;
          had_zero_width = false;
          continue;
        }
      } else if (!sr.any_rule_first_mask[ch]) {
        size_t skip = current_byte_pos + 1;
        while (skip < len && !sr.any_rule_first_mask[raw[skip]]) ++skip;
        current_byte_pos = skip;
        had_zero_width = false;
        continue;
      }

      // Maintain a monotonic word-end cursor so identifier-follow rules never rescan the same long
      // identifier repeatedly (prevents O(L^2) behavior on multi-kilobyte identifiers).
      const List<uint16_t>& cands = sr.dispatch_table[ch];
      if (is_pure_ascii && current_byte_pos >= ascii_word_end && isAsciiWordByteFast(ch)) {
        ascii_word_end = current_byte_pos + 1;
        while (ascii_word_end < len && isAsciiWordByteFast(raw[ascii_word_end])) ++ascii_word_end;
      }
      bool matched = false;
      for (uint16_t ridx : cands) {
        const TokenRule& tr = sr.token_rules[ridx];
        if (tr.exec_kind == FastExecKind::DELIMITED) {
          const DelimitedSpec& ds = tr.delim_spec;
          const size_t slen = ds.start.size();
          if (current_byte_pos + slen > len) continue;
          if (slen > 1 && std::memcmp(scan_text.data() + current_byte_pos + 1, ds.start.data() + 1, slen - 1) != 0) {
            continue;
          }
          matched = true;
          had_zero_width = false;
          const size_t body_start = current_byte_pos + slen;
          const size_t open_sc = cursor.byteToCol(current_byte_pos);
          const size_t open_ec = cursor.byteToCol(body_start);

          if (ds.kind == ScopeSkipKind::LINE_COMMENT) {
            if (ds.inner_state < 0) {
              const size_t line_ec = cursor.byteToCol(len);
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(line_ec - open_sc), ds.style_id);
            } else {
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(open_ec - open_sc), ds.style_id);
              delim_spans.clear();
              emitDelimitedBody(scan_text, body_start, len, ds.style_id, ds.inner_state, cursor, delim_spans);
              for (const CaptureGroupMatch& gm : delim_spans) {
                pushToken(static_cast<uint32_t>(gm.start), static_cast<uint32_t>(gm.length), gm.style);
              }
            }
            current_byte_pos = len;
            break;
          }

          size_t found = scanDelimitedEnd(scan_text, body_start, ds.end, ds.escape);
          if (found != std::string_view::npos) {
            const size_t close_end = found + ds.end.size();
            if (ds.inner_state < 0) {
              const size_t close_ec = cursor.byteToCol(close_end);
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(close_ec - open_sc), ds.style_id);
            } else {
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(open_ec - open_sc), ds.style_id);
              delim_spans.clear();
              emitDelimitedBody(scan_text, body_start, found, ds.style_id, ds.inner_state, cursor, delim_spans);
              for (const CaptureGroupMatch& gm : delim_spans) {
                pushToken(static_cast<uint32_t>(gm.start), static_cast<uint32_t>(gm.length), gm.style);
              }
              const size_t c_sc = cursor.byteToCol(found);
              const size_t c_ec = cursor.byteToCol(close_end);
              pushToken(static_cast<uint32_t>(c_sc), static_cast<uint32_t>(c_ec - c_sc), ds.style_id);
            }
            current_byte_pos = close_end;
          } else {
            if (ds.inner_state < 0) {
              const size_t line_ec = cursor.byteToCol(len);
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(line_ec - open_sc), ds.style_id);
            } else {
              pushToken(static_cast<uint32_t>(open_sc), static_cast<uint32_t>(open_ec - open_sc), ds.style_id);
              delim_spans.clear();
              emitDelimitedBody(scan_text, body_start, len, ds.style_id, ds.inner_state, cursor, delim_spans);
              for (const CaptureGroupMatch& gm : delim_spans) {
                pushToken(static_cast<uint32_t>(gm.start), static_cast<uint32_t>(gm.length), gm.style);
              }
            }
            current_byte_pos = len;
            if (ds.multi_line && ds.cont_state_id >= 0) {
              current_state = m_rule_->applyStateTransition(current_state, -1, ds.cont_state_id, 0);
            }
          }
          break;
        }

        int32_t style_id = 0;
        size_t match_end_byte = current_byte_pos;
        bool used_onig_groups = false;
        if (!runSingleRuleAt(tr, scan_text, current_byte_pos, is_pure_ascii, ascii_word_end, line_bits,
                             region, m_regex_retry_limit_, style_id, match_end_byte, used_onig_groups)) {
          continue;
        }
        matched = true;
        if (match_end_byte == current_byte_pos) {
          if (had_zero_width) {
            current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
            had_zero_width = false;
            break;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
          const size_t sc = cursor.byteToCol(current_byte_pos);
          const size_t ec = cursor.byteToCol(match_end_byte);
          const size_t col_len = ec - sc;
          if (!used_onig_groups) {
            pushToken(static_cast<uint32_t>(sc), static_cast<uint32_t>(col_len), style_id);
          } else {
            match_result.capture_groups.clear();
            const int32_t whole_sub = tr.getGroupSubState(0);
            if (whole_sub >= 0) {
              std::string_view sv(scan_text.data() + current_byte_pos, match_end_byte - current_byte_pos);
              expandSubStateMatches(sv, whole_sub, sc, 0, cursor.unit, match_result.capture_groups);
            } else if (tr.group_count > 0) {
              buildCaptureGroups(tr, region, 0, scan_text, current_byte_pos, match_end_byte, sc, cursor, match_result);
            }
            if (match_result.capture_groups.empty()) {
              pushToken(static_cast<uint32_t>(sc), static_cast<uint32_t>(col_len), style_id);
            } else {
              for (const CaptureGroupMatch& gm : match_result.capture_groups) {
                pushToken(static_cast<uint32_t>(gm.start), static_cast<uint32_t>(gm.length), gm.style);
              }
            }
          }
        }
        current_byte_pos = match_end_byte;
        if (tr.goto_state >= 0 || tr.push_state >= 0 || tr.pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, tr.goto_state, tr.push_state, tr.pop_count);
        }
        break;
      }

      if (!matched) {
        size_t next_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
        if (sr.has_bulk_fallback) {
          const size_t sc = cursor.byteToCol(current_byte_pos);
          const size_t ec = cursor.byteToCol(next_pos);
          pushToken(static_cast<uint32_t>(sc), static_cast<uint32_t>(ec - sc), sr.bulk_fallback_style_id);
        }
        current_byte_pos = next_pos;
        had_zero_width = false;
      }
    }

    out_end_state = m_rule_->applyLineEndState(current_state);
  }

  int32_t LineHighlightAnalyzer::advanceLineStateOnly(std::string_view text, int32_t start_state) const {
    if (text.empty() || m_rule_ == nullptr) {
      return start_state;
    }

    std::string_view scan_text = text;
    if (m_max_line_bytes_ > 0 && text.size() > m_max_line_bytes_) {
      scan_text = text.substr(0, Utf8Util::alignToUtf8Boundary(text, m_max_line_bytes_));
    }

    const int32_t init_top = m_rule_->resolveTopState(start_state);
    if (!m_rule_->containsRule(init_top)) {
      return start_state;
    }
    const StateRule& init_sr = m_rule_->getStateRule(init_top);
    size_t current_byte_pos = 0;
    size_t ascii_word_end = 0;
    int32_t current_state = start_state;

    // State-only fast path: if the current state is a multi-line delimited continuation or has a compile-time
    // boundary skip filter and none of the state-changing literals/bytes appear on this line, exit immediately.
    if (init_sr.is_delim_continuation) {
      size_t found = scanDelimitedEnd(scan_text, 0, init_sr.delim_cont_spec.end, init_sr.delim_cont_spec.escape);
      if (found == std::string_view::npos) {
        return start_state;
      }
      current_byte_pos = found + init_sr.delim_cont_spec.end.size();
      current_state = m_rule_->applyStateTransition(current_state, -1, -1, 1);
      if (current_byte_pos >= scan_text.size()) {
        return m_rule_->applyLineEndState(current_state);
      }
    } else if (init_top == start_state) {
      switch (init_sr.state_skip_kind) {
      case StateSkipFilterKind::NEVER_CHANGES:
        return init_sr.state_skip_eol_state;
      case StateSkipFilterKind::LITERALS:
        if (!containsAnyLiteral(scan_text, init_sr.state_skip_literals, init_sr.state_skip_mask)) {
          return init_sr.state_skip_eol_state;
        }
        break;
      case StateSkipFilterKind::BYTE_MASK:
        if (!containsAnyByteInMask(scan_text, init_sr.state_skip_mask)) {
          return init_sr.state_skip_eol_state;
        }
        break;
      default:
        break;
      }
    }

    uint64_t line_bits[2];
    const bool is_pure_ascii = computeLineAsciiBits(scan_text, line_bits);

    auto region_lease = ThreadOnigScratch::instance().acquireRegion();
    OnigRegion* region = region_lease.region;

    const unsigned char* raw = reinterpret_cast<const unsigned char*>(scan_text.data());
    const size_t len = scan_text.size();
    bool had_zero_width = false;

    int32_t cached_top_state = -1;
    const StateRule* cached_sr = nullptr;

    while (current_byte_pos < len) {
      const int32_t top_state = m_rule_->resolveTopState(current_state);
      if (top_state != cached_top_state) {
        if (!m_rule_->containsRule(top_state)) break;
        cached_sr = &m_rule_->getStateRule(top_state);
        cached_top_state = top_state;
      }
      const StateRule& sr = *cached_sr;

      if (sr.is_delim_continuation) {
        size_t found = scanDelimitedEnd(scan_text, current_byte_pos, sr.delim_cont_spec.end, sr.delim_cont_spec.escape);
        if (found == std::string_view::npos) {
          break;
        }
        current_byte_pos = found + sr.delim_cont_spec.end.size();
        current_state = m_rule_->applyStateTransition(current_state, -1, -1, 1);
        had_zero_width = false;
        continue;
      }

      if (!sr.use_fast_dispatch) {
        if (sr.regex == nullptr) break;
        int match_byte_pos = runOnigSearch(sr.regex, scan_text, current_byte_pos,
                                           region, m_regex_retry_limit_);
        if (match_byte_pos < 0) {
          if (!sr.has_g_anchor) break;
          current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
          had_zero_width = false;
          continue;
        }
        const int match_start_int = match_byte_pos;
        const int match_end_int = region->end[0];
        if (match_end_int < match_start_int) break;
        if (match_end_int == match_start_int) {
          if (had_zero_width) {
            current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
            had_zero_width = false;
            continue;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
        }
        int32_t goto_state = -1, push_state = -1, pop_count = 0;
        const int32_t* offsets = sr.token_group_offsets.data();
        const size_t rule_count = sr.token_group_offsets.size();
        for (size_t i = 0; i < rule_count; ++i) {
          int32_t g = offsets[i];
          if (region->beg[g] == match_start_int && region->end[g] == match_end_int) {
            const TokenRule& tr = sr.token_rules[i];
            goto_state = tr.goto_state;
            push_state = tr.push_state;
            pop_count = tr.pop_count;
            break;
          }
        }
        current_byte_pos = static_cast<size_t>(match_end_int);
        if (goto_state >= 0 || push_state >= 0 || pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, goto_state, push_state, pop_count);
        }
        continue;
      }

      const unsigned char ch = raw[current_byte_pos];
      if (sr.has_bulk_fallback) {
        if (!sr.bulk_stop_mask[ch]) {
          size_t run_end = current_byte_pos + 1;
          while (run_end < len && !sr.bulk_stop_mask[raw[run_end]]) ++run_end;
          current_byte_pos = run_end;
          had_zero_width = false;
          continue;
        }
      } else if (!sr.any_rule_first_mask[ch]) {
        size_t skip = current_byte_pos + 1;
        while (skip < len && !sr.any_rule_first_mask[raw[skip]]) ++skip;
        current_byte_pos = skip;
        had_zero_width = false;
        continue;
      }

      // Maintain a monotonic word-end cursor so identifier-follow rules never rescan the same long
      // identifier repeatedly (prevents O(L^2) behavior on multi-kilobyte identifiers).
      const List<uint16_t>& cands = sr.dispatch_table[ch];
      if (is_pure_ascii && current_byte_pos >= ascii_word_end && isAsciiWordByteFast(ch)) {
        ascii_word_end = current_byte_pos + 1;
        while (ascii_word_end < len && isAsciiWordByteFast(raw[ascii_word_end])) ++ascii_word_end;
      }
      bool matched = false;
      for (uint16_t ridx : cands) {
        const TokenRule& tr = sr.token_rules[ridx];
        if (tr.exec_kind == FastExecKind::DELIMITED) {
          const DelimitedSpec& ds = tr.delim_spec;
          const size_t slen = ds.start.size();
          if (current_byte_pos + slen > len) continue;
          if (slen > 1 && std::memcmp(scan_text.data() + current_byte_pos + 1, ds.start.data() + 1, slen - 1) != 0) {
            continue;
          }
          matched = true;
          had_zero_width = false;
          const size_t body_start = current_byte_pos + slen;
          if (ds.kind == ScopeSkipKind::LINE_COMMENT) {
            current_byte_pos = len;
            break;
          }
          size_t found = scanDelimitedEnd(scan_text, body_start, ds.end, ds.escape);
          if (found != std::string_view::npos) {
            current_byte_pos = found + ds.end.size();
          } else {
            current_byte_pos = len;
            if (ds.multi_line && ds.cont_state_id >= 0) {
              current_state = m_rule_->applyStateTransition(current_state, -1, ds.cont_state_id, 0);
            }
          }
          break;
        }

        int32_t style_id = 0;
        size_t match_end_byte = current_byte_pos;
        bool used_onig_groups = false;
        if (!runSingleRuleAt(tr, scan_text, current_byte_pos, is_pure_ascii, ascii_word_end, line_bits,
                             region, m_regex_retry_limit_, style_id, match_end_byte, used_onig_groups)) {
          continue;
        }
        matched = true;
        if (match_end_byte == current_byte_pos) {
          if (had_zero_width) {
            current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
            had_zero_width = false;
            break;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
        }
        current_byte_pos = match_end_byte;
        if (tr.goto_state >= 0 || tr.push_state >= 0 || tr.pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, tr.goto_state, tr.push_state, tr.pop_count);
        }
        break;
      }

      if (!matched) {
        current_byte_pos = advanceOneUtf8Char(scan_text, current_byte_pos);
        had_zero_width = false;
      }
    }

    return m_rule_->applyLineEndState(current_state);
  }

  bool LineHighlightAnalyzer::matchAtBytePosition(std::string_view text, size_t start_byte_pos, int32_t syntax_state,
                                                  OnigRegion* region, LineCursor& cursor, MatchResult& result,
                                                  size_t& out_match_end_byte) const {
    result.matched = false;
    result.start = 0;
    result.length = 0;
    result.state = -1;
    result.token_rule_idx = -1;
    result.matched_group = -1;
    result.style = 0;
    result.goto_state = -1;
    result.push_state = -1;
    result.pop_count = 0;
    result.capture_groups.clear();

    if (!m_rule_->containsRule(syntax_state)) {
      return false;
    }
    const StateRule& state_rule = m_rule_->getStateRule(syntax_state);
    if (state_rule.regex == nullptr) {
      return false;
    }

    int match_byte_pos = runOnigSearch(state_rule.regex, text, start_byte_pos, region, m_regex_retry_limit_);
    if (match_byte_pos < 0) {
      return false;
    }
    const size_t match_start_byte = static_cast<size_t>(match_byte_pos);
    if (region->end[0] < match_byte_pos) {
      return false;
    }
    const size_t match_end_byte = static_cast<size_t>(region->end[0]);
    out_match_end_byte = match_end_byte;

    const size_t match_start_col = cursor.byteToCol(match_start_byte);
    const size_t match_end_col = cursor.byteToCol(match_end_byte);
    const size_t match_length_cols = match_end_col - match_start_col;

    result.matched = true;
    result.start = match_start_col;
    result.length = match_length_cols;
    result.state = syntax_state;

    findMatchedRuleAndGroup(state_rule, region, text, match_start_byte, match_end_byte,
                            match_start_col, cursor, result);
    return true;
  }

  void LineHighlightAnalyzer::findMatchedRuleAndGroup(const StateRule& state_rule, const OnigRegion* region,
                                                      std::string_view text, size_t match_start_byte, size_t match_end_byte,
                                                      size_t match_start_col, LineCursor& cursor, MatchResult& result) const {
    const int start_int = static_cast<int>(match_start_byte);
    const int end_int = static_cast<int>(match_end_byte);
    const int32_t* offsets = state_rule.token_group_offsets.data();
    const size_t rule_count = state_rule.token_group_offsets.size();
    for (size_t rule_idx = 0; rule_idx < rule_count; ++rule_idx) {
      const int32_t token_group_start = offsets[rule_idx];
      if (region->beg[token_group_start] != start_int || region->end[token_group_start] != end_int) {
        continue;
      }

      const TokenRule& token_rule = state_rule.token_rules[rule_idx];
      result.token_rule_idx = static_cast<int32_t>(rule_idx);
      result.goto_state = token_rule.goto_state;
      result.push_state = token_rule.push_state;
      result.pop_count = token_rule.pop_count;
      result.style = token_rule.getGroupStyleId(0);
      result.matched_group = token_group_start;

      const int32_t whole_sub_state = token_rule.getGroupSubState(0);
      if (whole_sub_state >= 0) {
        std::string_view sub_view(text.data() + match_start_byte, match_end_byte - match_start_byte);
        expandSubStateMatches(sub_view, whole_sub_state, match_start_col, 0, cursor.unit, result.capture_groups);
        return;
      }
      if (token_rule.group_count > 0) {
        buildCaptureGroups(token_rule, region, token_rule.group_offset_start, text, match_start_byte, match_end_byte,
                           match_start_col, cursor, result);
      }
      return;
    }
  }

  void LineHighlightAnalyzer::buildCaptureGroups(const TokenRule& token_rule, const OnigRegion* region,
                                                 int32_t group_base_offset, std::string_view text, size_t match_start_byte,
                                                 size_t match_end_byte, size_t match_start_col, LineCursor& cursor,
                                                 MatchResult& result) const {
    const int start_int = static_cast<int>(match_start_byte);
    const int end_int = static_cast<int>(match_end_byte);
    size_t local_byte = match_start_byte;
    size_t local_col = match_start_col;

    for (int32_t group = 1; group <= token_rule.group_count; ++group) {
      const int32_t absolute_group = group + group_base_offset;
      const int group_start_byte_int = region->beg[absolute_group];
      const int group_end_byte_int = region->end[absolute_group];
      if (group_start_byte_int < start_int || group_end_byte_int > end_int || group_end_byte_int < group_start_byte_int) {
        continue;
      }
      const size_t group_start_byte = static_cast<size_t>(group_start_byte_int);
      const size_t group_end_byte = static_cast<size_t>(group_end_byte_int);

      size_t group_start_col;
      size_t group_end_col;
      if (cursor.fast_byte_eq_col) {
        group_start_col = group_start_byte;
        group_end_col = group_end_byte;
      } else {
        if (group_start_byte < local_byte) {
          local_byte = match_start_byte;
          local_col = match_start_col;
        }
        group_start_col = cursor.byteToColFrom(local_byte, local_col, group_start_byte);
        local_byte = group_start_byte;
        local_col = group_start_col;
        group_end_col = cursor.byteToColFrom(local_byte, local_col, group_end_byte);
        local_byte = group_end_byte;
        local_col = group_end_col;
      }
      const size_t group_length_cols = group_end_col - group_start_col;

      const int32_t sub_state = token_rule.getGroupSubState(group);
      if (sub_state >= 0) {
        std::string_view group_text(text.data() + group_start_byte, group_end_byte - group_start_byte);
        expandSubStateMatches(group_text, sub_state, group_start_col, group, cursor.unit, result.capture_groups);
      } else {
        CaptureGroupMatch group_match;
        group_match.group = group;
        group_match.style = token_rule.getGroupStyleId(group);
        group_match.start = group_start_col;
        group_match.length = group_length_cols;
        result.capture_groups.push_back(group_match);
      }
    }
  }

  void LineHighlightAnalyzer::expandSubStateMatches(std::string_view sub_text, int32_t sub_state,
                                                    size_t base_col_offset, int32_t group, ColumnUnit unit,
                                                    List<CaptureGroupMatch>& capture_groups) const {
    if (sub_text.empty()) {
      return;
    }
    uint64_t line_bits[2];
    const bool is_pure_ascii = computeLineAsciiBits(sub_text, line_bits);

    LineCursor sub_cursor;
    sub_cursor.text = sub_text;
    sub_cursor.unit = unit;
    sub_cursor.byte_pos = 0;
    sub_cursor.col_pos = 0;
    sub_cursor.fast_byte_eq_col = (unit == ColumnUnit::UTF8_BYTES) || is_pure_ascii;

    auto region_lease = ThreadOnigScratch::instance().acquireRegion();
    OnigRegion* region = region_lease.region;

    const unsigned char* raw = reinterpret_cast<const unsigned char*>(sub_text.data());
    const size_t len = sub_text.size();

    size_t sub_byte_pos = 0;
    size_t ascii_word_end = 0;
    int32_t current_state = sub_state;
    bool had_zero_width = false;
    MatchResult sub_result;
    List<CaptureGroupMatch> delim_spans;

    int32_t cached_top_state = -1;
    const StateRule* cached_sr = nullptr;

    auto emitSub = [&](size_t sc, size_t col_len, int32_t sid) {
      if (col_len > 0 && sid > 0) {
        capture_groups.push_back({group, sid, base_col_offset + sc, col_len});
      }
    };

    while (sub_byte_pos < len) {
      const int32_t top_state = m_rule_->resolveTopState(current_state);
      if (top_state != cached_top_state) {
        if (!m_rule_->containsRule(top_state)) break;
        cached_sr = &m_rule_->getStateRule(top_state);
        cached_top_state = top_state;
      }
      const StateRule& sr = *cached_sr;

      if (!sr.use_fast_dispatch) {
        size_t match_end_byte = sub_byte_pos;
        const bool matched = matchAtBytePosition(sub_text, sub_byte_pos, top_state,
                                                 region, sub_cursor, sub_result, match_end_byte);
        if (!matched) {
          if (!sr.has_g_anchor) break;
          sub_byte_pos = advanceOneUtf8Char(sub_text, sub_byte_pos);
          had_zero_width = false;
          continue;
        }
        if (sub_result.length == 0) {
          if (had_zero_width) {
            sub_byte_pos = advanceOneUtf8Char(sub_text, sub_byte_pos);
            had_zero_width = false;
            continue;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
        }
        if (sub_result.length > 0) {
          if (sub_result.capture_groups.empty()) {
            emitSub(sub_result.start, sub_result.length, sub_result.style);
          } else {
            for (const CaptureGroupMatch& sub_gm : sub_result.capture_groups) {
              emitSub(sub_gm.start, sub_gm.length, sub_gm.style);
            }
          }
        }
        sub_byte_pos = match_end_byte;
        if (sub_result.goto_state >= 0 || sub_result.push_state >= 0 || sub_result.pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, sub_result.goto_state,
                                                        sub_result.push_state, sub_result.pop_count);
        }
        continue;
      }

      const unsigned char ch = raw[sub_byte_pos];
      if (sr.has_bulk_fallback) {
        if (!sr.bulk_stop_mask[ch]) {
          size_t run_end = sub_byte_pos + 1;
          while (run_end < len && !sr.bulk_stop_mask[raw[run_end]]) ++run_end;
          const size_t sc = sub_cursor.byteToCol(sub_byte_pos);
          const size_t ec = sub_cursor.byteToCol(run_end);
          emitSub(sc, ec - sc, sr.bulk_fallback_style_id);
          sub_byte_pos = run_end;
          had_zero_width = false;
          continue;
        }
      } else if (!sr.any_rule_first_mask[ch]) {
        size_t skip = sub_byte_pos + 1;
        while (skip < len && !sr.any_rule_first_mask[raw[skip]]) ++skip;
        sub_byte_pos = skip;
        had_zero_width = false;
        continue;
      }

      const List<uint16_t>& cands = sr.dispatch_table[ch];
      if (is_pure_ascii && sub_byte_pos >= ascii_word_end && isAsciiWordByteFast(ch)) {
        ascii_word_end = sub_byte_pos + 1;
        while (ascii_word_end < len && isAsciiWordByteFast(raw[ascii_word_end])) ++ascii_word_end;
      }
      bool matched = false;
      for (uint16_t ridx : cands) {
        const TokenRule& tr = sr.token_rules[ridx];
        if (tr.exec_kind == FastExecKind::DELIMITED) {
          const DelimitedSpec& ds = tr.delim_spec;
          const size_t slen = ds.start.size();
          if (sub_byte_pos + slen > len) continue;
          if (slen > 1 && std::memcmp(sub_text.data() + sub_byte_pos + 1, ds.start.data() + 1, slen - 1) != 0) {
            continue;
          }
          matched = true;
          had_zero_width = false;
          const size_t body_start = sub_byte_pos + slen;
          const size_t open_sc = sub_cursor.byteToCol(sub_byte_pos);
          const size_t open_ec = sub_cursor.byteToCol(body_start);

          if (ds.kind == ScopeSkipKind::LINE_COMMENT) {
            if (ds.inner_state < 0) {
              const size_t line_ec = sub_cursor.byteToCol(len);
              emitSub(open_sc, line_ec - open_sc, ds.style_id);
            } else {
              emitSub(open_sc, open_ec - open_sc, ds.style_id);
              delim_spans.clear();
              emitDelimitedBody(sub_text, body_start, len, ds.style_id, ds.inner_state, sub_cursor, delim_spans);
              for (const CaptureGroupMatch& gm : delim_spans) emitSub(gm.start, gm.length, gm.style);
            }
            sub_byte_pos = len;
            break;
          }

          size_t found = scanDelimitedEnd(sub_text, body_start, ds.end, ds.escape);
          size_t body_end = (found == std::string_view::npos) ? len : found;
          if (ds.inner_state < 0) {
            const size_t end_byte = (found == std::string_view::npos) ? len : (found + ds.end.size());
            const size_t end_col = sub_cursor.byteToCol(end_byte);
            emitSub(open_sc, end_col - open_sc, ds.style_id);
            sub_byte_pos = end_byte;
          } else {
            emitSub(open_sc, open_ec - open_sc, ds.style_id);
            delim_spans.clear();
            emitDelimitedBody(sub_text, body_start, body_end, ds.style_id, ds.inner_state, sub_cursor, delim_spans);
            for (const CaptureGroupMatch& gm : delim_spans) emitSub(gm.start, gm.length, gm.style);
            if (found != std::string_view::npos) {
              const size_t close_end = found + ds.end.size();
              const size_t c_sc = sub_cursor.byteToCol(found);
              const size_t c_ec = sub_cursor.byteToCol(close_end);
              emitSub(c_sc, c_ec - c_sc, ds.style_id);
              sub_byte_pos = close_end;
            } else {
              sub_byte_pos = len;
            }
          }
          break;
        }

        int32_t style_id = 0;
        size_t match_end_byte = sub_byte_pos;
        bool used_onig_groups = false;
        if (!runSingleRuleAt(tr, sub_text, sub_byte_pos, is_pure_ascii, ascii_word_end, line_bits,
                             region, m_regex_retry_limit_, style_id, match_end_byte, used_onig_groups)) {
          continue;
        }
        matched = true;
        if (match_end_byte == sub_byte_pos) {
          if (had_zero_width) {
            sub_byte_pos = advanceOneUtf8Char(sub_text, sub_byte_pos);
            had_zero_width = false;
            break;
          }
          had_zero_width = true;
        } else {
          had_zero_width = false;
          const size_t sc = sub_cursor.byteToCol(sub_byte_pos);
          const size_t ec = sub_cursor.byteToCol(match_end_byte);
          const size_t col_len = ec - sc;
          if (!used_onig_groups) {
            emitSub(sc, col_len, style_id);
          } else {
            sub_result.capture_groups.clear();
            const int32_t whole_sub = tr.getGroupSubState(0);
            if (whole_sub >= 0) {
              std::string_view sv(sub_text.data() + sub_byte_pos, match_end_byte - sub_byte_pos);
              expandSubStateMatches(sv, whole_sub, sc, 0, sub_cursor.unit, sub_result.capture_groups);
            } else if (tr.group_count > 0) {
              buildCaptureGroups(tr, region, 0, sub_text, sub_byte_pos, match_end_byte, sc, sub_cursor, sub_result);
            }
            if (sub_result.capture_groups.empty()) {
              emitSub(sc, col_len, style_id);
            } else {
              for (const CaptureGroupMatch& sub_gm : sub_result.capture_groups) {
                emitSub(sub_gm.start, sub_gm.length, sub_gm.style);
              }
            }
          }
        }
        sub_byte_pos = match_end_byte;
        if (tr.goto_state >= 0 || tr.push_state >= 0 || tr.pop_count > 0) {
          current_state = m_rule_->applyStateTransition(current_state, tr.goto_state, tr.push_state, tr.pop_count);
        }
        break;
      }

      if (!matched) {
        size_t next_pos = advanceOneUtf8Char(sub_text, sub_byte_pos);
        if (sr.has_bulk_fallback) {
          const size_t sc = sub_cursor.byteToCol(sub_byte_pos);
          const size_t ec = sub_cursor.byteToCol(next_pos);
          emitSub(sc, ec - sc, sr.bulk_fallback_style_id);
        }
        sub_byte_pos = next_pos;
        had_zero_width = false;
      }
    }
  }

} // namespace NS_SWEETLINE
