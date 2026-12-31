#ifndef SWEETLINE_LAZY_DFA_H
#define SWEETLINE_LAZY_DFA_H

#include <array>
#include <cstdint>
#include <string_view>
#include "sweetline/macro.h"

namespace NS_SWEETLINE {

  /// Fast O(1) flat open-addressed keyword lookup table with transparent string_view lookup
  class KeywordTable {
  public:
    struct Entry {
      U8String word;
      int32_t style_id {0};
      uint64_t hash {0};
    };

    KeywordTable() = default;

    void configure(bool case_insensitive, std::string_view extra_word_chars = {});
    void addWord(std::string_view word, int32_t style_id);
    void finalize();

    bool empty() const { return m_count_ == 0; }
    bool isCaseInsensitive() const { return m_case_insensitive_; }
    bool hasCustomWordChars() const { return m_has_custom_word_chars_; }

    /// Fill first-byte dispatch mask for all words in this table
    void populateFirstBytes(uint8_t first_bytes[256]) const;

    /// Check if byte can start or continue a keyword
    inline bool isStartChar(unsigned char c) const { return m_start_mask_[c] != 0; }
    inline bool isContChar(unsigned char c) const { return m_cont_mask_[c] != 0; }

    /// Attempt anchored word-bounded match at `pos`.
    /// Returns matched byte length (> 0) and writes `out_style_id`, or 0 on miss, or -2 on non-ASCII boundary bailout.
    int32_t matchAt(std::string_view text, size_t pos, bool enforce_ascii_bailout, int32_t& out_style_id) const;

  private:
    static uint64_t hashWord(std::string_view sv, bool ci);
    static bool equalsWord(std::string_view a, std::string_view b, bool ci);

    bool m_case_insensitive_ {false};
    bool m_has_custom_word_chars_ {false};
    size_t m_count_ {0};
    size_t m_min_len_ {0};
    size_t m_max_len_ {0};
    uint8_t m_start_mask_[256] {};
    uint8_t m_cont_mask_[256] {};
    List<Entry> m_entries_;
    List<int32_t> m_slots_; ///< Index into m_entries_, or -1 if empty
    size_t m_mask_ {0};
  };

  /// Compiled single-rule deterministic finite automaton over ASCII bytes [0..127]
  /// Pre-determinized up to kMaxStates at compile time: 100% immutable and lock-free at runtime!
  class TokenDfa {
  public:
    static constexpr int32_t kNoMatch = -1;
    static constexpr int32_t kBailout = -2; ///< Encountered non-ASCII byte where UTF-8 Oniguruma is needed
    static constexpr uint16_t kDeadState = 0xFFFFU;
    static constexpr size_t kMaxStates = 256;

    /// Try to compile `pattern` into a fast lock-free byte DFA.
    /// Returns true iff the pattern is 100% semantically exact under this DFA (on ASCII input).
    bool compile(std::string_view pattern);

    bool valid() const { return m_valid_; }

    /// Anchored match at `pos`.
    /// Returns match byte length (>= 0) on match, kNoMatch (-1) on miss, or kBailout (-2) if non-ASCII fallback needed.
    int32_t matchAt(std::string_view text, size_t pos) const;

  private:
    bool m_valid_ {false};
    bool m_anchor_line_start_ {false};
    bool m_anchor_line_end_ {false};
    bool m_anchor_word_start_ {false};
    bool m_anchor_word_end_ {false};
    bool m_uses_ascii_word_boundary_ {false};
    bool m_bailout_on_non_ascii_ {true};
    uint16_t m_start_state_ {0};
    uint16_t m_num_states_ {0};
    List<uint16_t> m_trans_;  ///< Flat [state * 128 + byte] -> next state or kDeadState
    List<uint8_t> m_accept_;  ///< 1 if accepting state
  };

  /// Conservative static analysis extracted from an Oniguruma regex pattern
  struct RegexStaticInfo {
    bool analyzed {false};
    bool can_match_empty {false};
    bool case_insensitive {false};
    bool has_g_anchor {false};
    bool needs_line_start {false};
    bool needs_word_start {false};
    bool is_any_single_char {false};
    bool exact_literal {false};
    bool has_ident_prefix {false};
    bool ident_follow_require_space {false};
    bool ident_follow_allow_space {false};
    char ident_follow_char {'\0'};
    bool is_keyword_alternation {false};
    int32_t keyword_capture_group {0}; ///< 0 if non-capturing \b(?:...)\b, 1 if \b(...)\b

    uint8_t first_bytes[256] {};
    uint64_t req_ascii[2] {0, 0}; ///< 128-bit mask of mandatory ASCII bytes in any match
    U8String literal_prefix;
    List<U8String> branch_required_literals; ///< Non-empty iff every branch requires one of these literals
    List<U8String> extracted_keywords;

    void setAllFirstBytes();
  };

  /// Perform conservative static analysis on an Oniguruma regex pattern
  RegexStaticInfo analyzeRegexStatic(std::string_view pattern);

  /// Fast literal substring search helpers
  bool containsAnyLiteral(std::string_view text, const List<U8String>& literals, const uint8_t first_mask[256]);
  bool containsAnyByteInMask(std::string_view text, const uint8_t mask[256]);

} // namespace NS_SWEETLINE

#endif //SWEETLINE_LAZY_DFA_H
