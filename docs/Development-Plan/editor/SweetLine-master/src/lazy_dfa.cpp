#include <algorithm>
#include <cstring>
#include <map>
#include <queue>
#include <set>
#include "lazy_dfa.h"

namespace NS_SWEETLINE {

  namespace {
    inline bool isAsciiWordByte(unsigned char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    inline bool isAsciiAlphaOrUnderscore(unsigned char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
    }

    inline unsigned char toLowerAscii(unsigned char c) {
      return (c >= 'A' && c <= 'Z') ? static_cast<unsigned char>(c + ('a' - 'A')) : c;
    }

    inline unsigned char toUpperAscii(unsigned char c) {
      return (c >= 'a' && c <= 'z') ? static_cast<unsigned char>(c - ('a' - 'A')) : c;
    }

    inline bool isAsciiSpaceByte(unsigned char c) {
      return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\v';
    }

    inline bool isAsciiDigitByte(unsigned char c) {
      return c >= '0' && c <= '9';
    }

    inline void setByte(uint8_t mask[256], unsigned char c, bool ci) {
      mask[c] = 1;
      if (ci) {
        if (c >= 'A' && c <= 'Z') mask[toLowerAscii(c)] = 1;
        else if (c >= 'a' && c <= 'z') mask[toUpperAscii(c)] = 1;
      }
    }

    inline void setWordClass(uint8_t mask[256]) {
      for (int c = '0'; c <= '9'; ++c) mask[c] = 1;
      for (int c = 'A'; c <= 'Z'; ++c) mask[c] = 1;
      for (int c = 'a'; c <= 'z'; ++c) mask[c] = 1;
      mask['_'] = 1;
      // Oniguruma UTF-8 \w can also match non-ASCII Unicode letters
      for (int c = 128; c < 256; ++c) mask[c] = 1;
    }

    inline void setNonWordClass(uint8_t mask[256]) {
      for (int c = 0; c < 256; ++c) {
        if (c >= 128 || !isAsciiWordByte(static_cast<unsigned char>(c))) {
          mask[c] = 1;
        }
      }
    }

    inline void setDigitClass(uint8_t mask[256]) {
      for (int c = '0'; c <= '9'; ++c) mask[c] = 1;
    }

    inline void setNonDigitClass(uint8_t mask[256]) {
      for (int c = 0; c < 256; ++c) {
        if (c < '0' || c > '9') mask[c] = 1;
      }
    }

    inline void setSpaceClass(uint8_t mask[256]) {
      mask[' '] = mask['\t'] = mask['\n'] = mask['\r'] = mask['\f'] = mask['\v'] = 1;
      for (int c = 128; c < 256; ++c) mask[c] = 1;
    }

    inline void setNonSpaceClass(uint8_t mask[256]) {
      for (int c = 0; c < 256; ++c) {
        if (c >= 128 || !isAsciiSpaceByte(static_cast<unsigned char>(c))) mask[c] = 1;
      }
    }

    inline void setAllBytes(uint8_t mask[256]) {
      std::memset(mask, 1, 256);
    }

    inline void mergeMask(uint8_t dst[256], const uint8_t src[256]) {
      for (int i = 0; i < 256; ++i) {
        dst[i] |= src[i];
      }
    }

    // Parse an escape sequence at pattern[pos] == '\\'. Advances pos past escape.
    // Returns true if it represents a single fixed byte (`out_byte`), false if class/assertion/special.
    enum class EscapeKind {
      LITERAL_BYTE,
      CHAR_CLASS,
      ZERO_WIDTH_ASSERTION,
      UNSUPPORTED
    };

    EscapeKind parseEscape(std::string_view p, size_t& pos, unsigned char& out_byte,
                           uint8_t out_class[256], bool in_char_class, bool ci) {
      if (pos + 1 >= p.size()) {
        return EscapeKind::UNSUPPORTED;
      }
      char c = p[pos + 1];
      pos += 2;
      switch (c) {
      case 'n': out_byte = '\n'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'r': out_byte = '\r'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 't': out_byte = '\t'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'f': out_byte = '\f'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'v': out_byte = '\v'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'a': out_byte = '\a'; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'e': out_byte = 0x1B; setByte(out_class, out_byte, false); return EscapeKind::LITERAL_BYTE;
      case 'd': setDigitClass(out_class); return EscapeKind::CHAR_CLASS;
      case 'D': setNonDigitClass(out_class); return EscapeKind::CHAR_CLASS;
      case 'w': setWordClass(out_class); return EscapeKind::CHAR_CLASS;
      case 'W': setNonWordClass(out_class); return EscapeKind::CHAR_CLASS;
      case 's': setSpaceClass(out_class); return EscapeKind::CHAR_CLASS;
      case 'S': setNonSpaceClass(out_class); return EscapeKind::CHAR_CLASS;
      case 'h':
        out_class[' '] = out_class['\t'] = 1;
        for (int b = 128; b < 256; ++b) out_class[b] = 1;
        return EscapeKind::CHAR_CLASS;
      case 'H':
        for (int b = 0; b < 256; ++b) {
          if (b != ' ' && b != '\t') out_class[b] = 1;
        }
        return EscapeKind::CHAR_CLASS;
      case 'b':
        if (in_char_class) {
          out_byte = '\b';
          setByte(out_class, out_byte, false);
          return EscapeKind::LITERAL_BYTE;
        }
        return EscapeKind::ZERO_WIDTH_ASSERTION;
      case 'B':
      case 'A':
      case 'z':
      case 'Z':
      case 'G':
        if (in_char_class) return EscapeKind::UNSUPPORTED;
        return EscapeKind::ZERO_WIDTH_ASSERTION;
      case 'p':
      case 'P':
      case 'x':
      case 'u':
      case 'U':
      case 'c':
      case 'C':
      case 'M':
      case 'k':
      case 'g':
      case 'K':
      case 'Q':
      case 'E':
      case 'R':
      case 'X':
      case '0': case '1': case '2': case '3': case '4':
      case '5': case '6': case '7': case '8': case '9':
        return EscapeKind::UNSUPPORTED;
      default:
        out_byte = static_cast<unsigned char>(c);
        setByte(out_class, out_byte, ci);
        return EscapeKind::LITERAL_BYTE;
      }
    }

    // Parse a bracket expression `[...]` starting at p[pos] == '['. Advances pos past closing ']'.
    // Returns false if unsupported (e.g. POSIX [:...:], nested intersection [a&&[b]], invalid).
    bool parseCharClass(std::string_view p, size_t& pos, uint8_t out_mask[256], bool ci, bool& out_ascii_safe) {
      std::memset(out_mask, 0, 256);
      out_ascii_safe = true;
      if (pos >= p.size() || p[pos] != '[') return false;
      size_t i = pos + 1;
      bool negated = false;
      if (i < p.size() && p[i] == '^') {
        negated = true;
        ++i;
      }
      bool first = true;
      bool have_prev = false;
      unsigned char prev_byte = 0;

      while (i < p.size()) {
        if (p[i] == ']' && !first) {
          if (negated) {
            for (int b = 0; b < 256; ++b) {
              out_mask[b] = out_mask[b] ? 0 : 1;
            }
            out_ascii_safe = false; // negated class can match non-ASCII UTF-8 chars
          }
          pos = i + 1;
          return true;
        }
        first = false;

        // Check POSIX class [:...:] or nested class intersection &&
        if (p[i] == '[' && i + 1 < p.size() && (p[i + 1] == ':' || p[i + 1] == '.' || p[i + 1] == '=')) {
          return false;
        }
        if (p[i] == '&' && i + 1 < p.size() && p[i + 1] == '&') {
          return false;
        }

        // Check range a-z
        if (p[i] == '-' && have_prev && i + 1 < p.size() && p[i + 1] != ']') {
          ++i;
          unsigned char end_byte = 0;
          uint8_t tmp[256] {};
          if (p[i] == '\\') {
            EscapeKind ek = parseEscape(p, i, end_byte, tmp, true, ci);
            if (ek != EscapeKind::LITERAL_BYTE) return false;
          } else {
            end_byte = static_cast<unsigned char>(p[i++]);
          }
          if (end_byte < prev_byte || end_byte >= 128 || prev_byte >= 128) {
            return false;
          }
          for (int b = prev_byte; b <= end_byte; ++b) {
            setByte(out_mask, static_cast<unsigned char>(b), ci);
          }
          have_prev = false;
          continue;
        }

        if (p[i] == '\\') {
          unsigned char lit = 0;
          uint8_t tmp[256] {};
          EscapeKind ek = parseEscape(p, i, lit, tmp, true, ci);
          if (ek == EscapeKind::LITERAL_BYTE) {
            mergeMask(out_mask, tmp);
            have_prev = true;
            prev_byte = lit;
            if (lit >= 128) out_ascii_safe = false;
          } else if (ek == EscapeKind::CHAR_CLASS) {
            mergeMask(out_mask, tmp);
            have_prev = false;
            out_ascii_safe = false;
          } else {
            return false;
          }
        } else {
          unsigned char b = static_cast<unsigned char>(p[i++]);
          if (b >= 128) {
            // Non-ASCII literal inside char class: bail out conservatively
            return false;
          }
          setByte(out_mask, b, ci);
          have_prev = true;
          prev_byte = b;
        }
      }
      return false; // unclosed '['
    }

    // Find matching closing ')' for '(' at p[open_pos]. Returns npos if not found.
    size_t findMatchingParen(std::string_view p, size_t open_pos) {
      int depth = 0;
      bool in_class = false;
      for (size_t i = open_pos; i < p.size(); ++i) {
        char c = p[i];
        if (c == '\\') {
          ++i;
          continue;
        }
        if (in_class) {
          if (c == ']') in_class = false;
          continue;
        }
        if (c == '[') {
          in_class = true;
          if (i + 1 < p.size() && p[i + 1] == '^') ++i;
          if (i + 1 < p.size() && p[i + 1] == ']') ++i;
          continue;
        }
        if (c == '(') {
          ++depth;
        } else if (c == ')') {
          --depth;
          if (depth == 0) return i;
        }
      }
      return std::string_view::npos;
    }

    // Split a slice [start, end) by top-level '|' (outside parens and char classes).
    void splitTopLevelAlternation(std::string_view p, size_t start, size_t end,
                                  List<std::pair<size_t, size_t>>& branches) {
      branches.clear();
      int depth = 0;
      bool in_class = false;
      size_t seg_start = start;
      for (size_t i = start; i < end; ++i) {
        char c = p[i];
        if (c == '\\') {
          ++i;
          continue;
        }
        if (in_class) {
          if (c == ']') in_class = false;
          continue;
        }
        if (c == '[') {
          in_class = true;
          if (i + 1 < end && p[i + 1] == '^') ++i;
          if (i + 1 < end && p[i + 1] == ']') ++i;
          continue;
        }
        if (c == '(') {
          ++depth;
        } else if (c == ')') {
          if (depth > 0) --depth;
        } else if (c == '|' && depth == 0) {
          branches.push_back({seg_start, i});
          seg_start = i + 1;
        }
      }
      branches.push_back({seg_start, end});
    }

    // Parse quantifier starting at p[pos]. Advances pos past quantifier (and lazy/possessive modifier).
    // Returns {min_rep, max_rep (-1 = unbounded), is_lazy_or_possessive}.
    struct QuantInfo {
      int min_rep {1};
      int max_rep {1};
      bool has_quant {false};
      bool lazy_or_possessive {false};
    };

    QuantInfo parseQuantifier(std::string_view p, size_t& pos) {
      QuantInfo q;
      if (pos >= p.size()) return q;
      char c = p[pos];
      if (c == '*') {
        q.has_quant = true; q.min_rep = 0; q.max_rep = -1; ++pos;
      } else if (c == '+') {
        q.has_quant = true; q.min_rep = 1; q.max_rep = -1; ++pos;
      } else if (c == '?') {
        q.has_quant = true; q.min_rep = 0; q.max_rep = 1; ++pos;
      } else if (c == '{') {
        size_t j = pos + 1;
        int m = 0;
        bool has_m = false;
        while (j < p.size() && p[j] >= '0' && p[j] <= '9') {
          m = m * 10 + (p[j] - '0');
          has_m = true;
          ++j;
          if (m > 10000) return q;
        }
        if (has_m && j < p.size() && p[j] == '}') {
          q.has_quant = true; q.min_rep = m; q.max_rep = m; pos = j + 1;
        } else if (has_m && j < p.size() && p[j] == ',') {
          ++j;
          if (j < p.size() && p[j] == '}') {
            q.has_quant = true; q.min_rep = m; q.max_rep = -1; pos = j + 1;
          } else {
            int n = 0;
            bool has_n = false;
            while (j < p.size() && p[j] >= '0' && p[j] <= '9') {
              n = n * 10 + (p[j] - '0');
              has_n = true;
              ++j;
              if (n > 10000) return q;
            }
            if (has_n && j < p.size() && p[j] == '}') {
              q.has_quant = true; q.min_rep = m; q.max_rep = n; pos = j + 1;
            }
          }
        }
      }
      if (q.has_quant && pos < p.size() && (p[pos] == '?' || p[pos] == '+')) {
        q.lazy_or_possessive = true;
        ++pos;
      }
      return q;
    }

    // Check if pattern contains inline option flags like (?i) or (?m) or (?x)
    bool hasInlineFlags(std::string_view p) {
      bool in_class = false;
      for (size_t i = 0; i + 2 < p.size(); ++i) {
        if (p[i] == '\\') { ++i; continue; }
        if (in_class) { if (p[i] == ']') in_class = false; continue; }
        if (p[i] == '[') {
          in_class = true;
          if (i + 1 < p.size() && p[i + 1] == '^') ++i;
          if (i + 1 < p.size() && p[i + 1] == ']') ++i;
          continue;
        }
        if (p[i] == '(' && p[i + 1] == '?') {
          char f = p[i + 2];
          if (f == 'i' || f == 'm' || f == 'x' || f == 's' || f == '-') {
            return true;
          }
        }
      }
      return false;
    }

    // Check if pattern uses \G anchor
    bool detectGAnchor(std::string_view p) {
      bool in_class = false;
      for (size_t i = 0; i + 1 < p.size(); ++i) {
        if (p[i] == '\\') {
          if (!in_class && p[i + 1] == 'G') return true;
          ++i;
          continue;
        }
        if (in_class) {
          if (p[i] == ']') in_class = false;
          continue;
        }
        if (p[i] == '[') {
          in_class = true;
          if (i + 1 < p.size() && p[i + 1] == '^') ++i;
          if (i + 1 < p.size() && p[i + 1] == ']') ++i;
        }
      }
      return false;
    }

    // Recursive static analysis of a regex subrange [start, end)
    struct SubAnalysis {
      bool ok {true};
      bool can_match_empty {false};
      uint8_t first_bytes[256] {};
      uint64_t req_ascii[2] {0, 0};
      U8String literal_prefix;
      bool exact_literal {false};
    };

    SubAnalysis analyzeSubRange(std::string_view p, size_t start, size_t end, bool ci, int depth) {
      SubAnalysis res;
      if (depth > 24) {
        res.ok = false;
        setAllBytes(res.first_bytes);
        res.can_match_empty = true;
        return res;
      }

      List<std::pair<size_t, size_t>> branches;
      splitTopLevelAlternation(p, start, end, branches);
      if (branches.size() > 1) {
        res.can_match_empty = false;
        res.exact_literal = false;
        bool first_branch = true;
        uint64_t common_req[2] {~0ULL, ~0ULL};
        for (const auto& [bstart, bend] : branches) {
          SubAnalysis br = analyzeSubRange(p, bstart, bend, ci, depth + 1);
          if (!br.ok) {
            res.ok = false;
            setAllBytes(res.first_bytes);
            res.can_match_empty = true;
            res.req_ascii[0] = res.req_ascii[1] = 0;
            return res;
          }
          mergeMask(res.first_bytes, br.first_bytes);
          res.can_match_empty = res.can_match_empty || br.can_match_empty;
          if (first_branch) {
            common_req[0] = br.req_ascii[0];
            common_req[1] = br.req_ascii[1];
            first_branch = false;
          } else {
            common_req[0] &= br.req_ascii[0];
            common_req[1] &= br.req_ascii[1];
          }
        }
        res.req_ascii[0] = common_req[0];
        res.req_ascii[1] = common_req[1];
        return res;
      }

      // Single concatenation sequence [start, end)
      bool prefix_still_nullable = true;
      bool prefix_still_literal = !ci;
      bool all_exact_literal = !ci;
      size_t i = start;

      while (i < end) {
        char c = p[i];

        // Anchors
        if (c == '^' || c == '$') {
          ++i;
          all_exact_literal = false;
          continue;
        }

        uint8_t atom_first[256] {};
        bool atom_nullable = false;
        bool atom_is_single_lit = false;
        unsigned char atom_lit_byte = 0;
        uint64_t atom_req[2] {0, 0};
        U8String atom_lit_prefix;
        bool atom_exact_lit = false;

        if (c == '\\') {
          unsigned char lit = 0;
          uint8_t cls[256] {};
          EscapeKind ek = parseEscape(p, i, lit, cls, false, ci);
          if (ek == EscapeKind::ZERO_WIDTH_ASSERTION) {
            all_exact_literal = false;
            continue;
          }
          if (ek == EscapeKind::LITERAL_BYTE) {
            mergeMask(atom_first, cls);
            atom_is_single_lit = !ci && lit < 128;
            atom_lit_byte = lit;
            if (atom_is_single_lit) {
              atom_req[lit >> 6] |= (1ULL << (lit & 63));
              atom_lit_prefix.assign(1, static_cast<char>(lit));
              atom_exact_lit = true;
            }
          } else if (ek == EscapeKind::CHAR_CLASS) {
            mergeMask(atom_first, cls);
            all_exact_literal = false;
          } else {
            res.ok = false;
            setAllBytes(res.first_bytes);
            res.can_match_empty = true;
            return res;
          }
        } else if (c == '.') {
          setAllBytes(atom_first);
          atom_first['\n'] = 0;
          ++i;
          all_exact_literal = false;
        } else if (c == '[') {
          bool ascii_safe = true;
          if (!parseCharClass(p, i, atom_first, ci, ascii_safe)) {
            // Skip past closing ']' conservatively
            res.ok = false;
            setAllBytes(res.first_bytes);
            res.can_match_empty = true;
            return res;
          }
          all_exact_literal = false;
        } else if (c == '(') {
          size_t close_pos = findMatchingParen(p, i);
          if (close_pos == std::string_view::npos || close_pos >= end) {
            res.ok = false;
            setAllBytes(res.first_bytes);
            res.can_match_empty = true;
            return res;
          }
          size_t body_start = i + 1;
          bool is_assertion_group = false;
          if (body_start < close_pos && p[body_start] == '?') {
            if (body_start + 1 < close_pos && p[body_start + 1] == ':') {
              body_start += 2;
            } else if (body_start + 1 < close_pos && (p[body_start + 1] == '=' || p[body_start + 1] == '!')) {
              is_assertion_group = true;
            } else if (body_start + 2 < close_pos && p[body_start + 1] == '<'
                       && (p[body_start + 2] == '=' || p[body_start + 2] == '!')) {
              is_assertion_group = true;
            } else if (body_start + 1 < close_pos && p[body_start + 1] == '>') {
              body_start += 2; // atomic group (?>...)
            } else {
              res.ok = false;
              setAllBytes(res.first_bytes);
              res.can_match_empty = true;
              return res;
            }
          }
          i = close_pos + 1;
          if (is_assertion_group) {
            all_exact_literal = false;
            // Zero-width lookaround does not consume match bytes
            parseQuantifier(p, i);
            continue;
          }
          SubAnalysis grp = analyzeSubRange(p, body_start, close_pos, ci, depth + 1);
          if (!grp.ok) {
            res.ok = false;
            setAllBytes(res.first_bytes);
            res.can_match_empty = true;
            return res;
          }
          mergeMask(atom_first, grp.first_bytes);
          atom_nullable = grp.can_match_empty;
          atom_req[0] = grp.req_ascii[0];
          atom_req[1] = grp.req_ascii[1];
          atom_lit_prefix = grp.literal_prefix;
          atom_exact_lit = grp.exact_literal;
        } else if (c == ')' || c == '*' || c == '+' || c == '?') {
          res.ok = false;
          setAllBytes(res.first_bytes);
          res.can_match_empty = true;
          return res;
        } else {
          unsigned char b = static_cast<unsigned char>(c);
          setByte(atom_first, b, ci);
          atom_is_single_lit = !ci && b < 128;
          atom_lit_byte = b;
          if (atom_is_single_lit) {
            atom_req[b >> 6] |= (1ULL << (b & 63));
            atom_lit_prefix.assign(1, static_cast<char>(b));
            atom_exact_lit = true;
          } else {
            all_exact_literal = false;
          }
          ++i;
        }

        // Quantifier after atom
        QuantInfo q = parseQuantifier(p, i);
        if (q.has_quant) {
          if (q.min_rep == 0) {
            atom_nullable = true;
            atom_req[0] = atom_req[1] = 0;
            atom_lit_prefix.clear();
            atom_exact_lit = false;
            all_exact_literal = false;
          } else if (q.min_rep == 1 && q.max_rep == 1) {
            // {1} - exact
          } else {
            all_exact_literal = false;
            if (!atom_exact_lit) {
              // e.g. (ab)+ still has literal prefix "ab"
            } else if (q.min_rep > 1 && atom_lit_prefix.size() * static_cast<size_t>(q.min_rep) <= 16) {
              U8String rep;
              for (int k = 0; k < q.min_rep; ++k) rep += atom_lit_prefix;
              atom_lit_prefix = std::move(rep);
              atom_exact_lit = (q.min_rep == q.max_rep);
            } else {
              atom_exact_lit = false;
            }
          }
        }

        if (prefix_still_nullable) {
          mergeMask(res.first_bytes, atom_first);
          if (!atom_nullable) {
            prefix_still_nullable = false;
          }
        }
        if (prefix_still_literal) {
          if (!atom_lit_prefix.empty() && res.literal_prefix.size() < 16) {
            size_t avail = 16 - res.literal_prefix.size();
            res.literal_prefix.append(atom_lit_prefix.data(), std::min(avail, atom_lit_prefix.size()));
          }
          if (!atom_exact_lit) {
            prefix_still_literal = false;
          }
        }
        if (!atom_exact_lit) {
          all_exact_literal = false;
        }
        res.req_ascii[0] |= atom_req[0];
        res.req_ascii[1] |= atom_req[1];
      }

      res.can_match_empty = prefix_still_nullable;
      res.exact_literal = all_exact_literal && !res.literal_prefix.empty() && !res.can_match_empty;
      return res;
    }

    // Check if pattern is strictly \b(?:w1|w2|...)\b or \b(w1|w2|...)\b with pure ASCII word literals
    bool tryExtractKeywordAlternation(std::string_view p, List<U8String>& out_words, int32_t& out_group) {
      if (p.size() < 7) return false;
      if (p.substr(0, 2) != "\\b" || p.substr(p.size() - 2) != "\\b") return false;
      size_t start = 2;
      size_t end = p.size() - 2;
      if (start >= end || p[start] != '(' || p[end - 1] != ')') return false;
      if (findMatchingParen(p, start) != end - 1) return false;

      size_t inner_start = start + 1;
      size_t inner_end = end - 1;
      int32_t cap_group = 1;
      if (inner_start + 1 < inner_end && p[inner_start] == '?' && p[inner_start + 1] == ':') {
        inner_start += 2;
        cap_group = 0;
      } else if (inner_start < inner_end && p[inner_start] == '?') {
        return false;
      }

      List<U8String> words;
      size_t cur = inner_start;
      for (size_t i = inner_start; i <= inner_end; ++i) {
        if (i == inner_end || p[i] == '|') {
          size_t len = i - cur;
          if (len == 0) return false;
          for (size_t k = cur; k < i; ++k) {
            if (!isAsciiWordByte(static_cast<unsigned char>(p[k]))) {
              return false;
            }
          }
          words.emplace_back(p.data() + cur, len);
          cur = i + 1;
        }
      }
      if (words.empty()) return false;
      out_words = std::move(words);
      out_group = cap_group;
      return true;
    }

    // Detect leading ASCII identifier pattern + following space or delimiter char
    // Recognizes: [optional \b] [optional (] (?: [a-zA-Z_]\w* | [a-zA-Z_][a-zA-Z0-9_]* ) [optional )]
    // followed by [ \t\f]+  OR  [ \t\f]* + mandatory non-word non-space literal char (e.g. '(', '<', ':')
    void detectIdentFollowHint(std::string_view p, RegexStaticInfo& info) {
      if (info.case_insensitive) return;
      // Must not have top-level alternation
      List<std::pair<size_t, size_t>> branches;
      splitTopLevelAlternation(p, 0, p.size(), branches);
      if (branches.size() > 1) return;

      size_t pos = 0;
      if (pos + 2 <= p.size() && p.substr(pos, 2) == "\\b") pos += 2;

      bool wrapped = false;
      if (pos < p.size() && p[pos] == '(') {
        if (pos + 2 < p.size() && p[pos + 1] == '?' && p[pos + 2] == ':') {
          pos += 3;
          wrapped = true;
        } else if (pos + 1 < p.size() && p[pos + 1] != '?') {
          pos += 1;
          wrapped = true;
        }
      }

      static constexpr std::string_view kIdent1 = "[a-zA-Z_]\\w*";
      static constexpr std::string_view kIdent2 = "[A-Za-z_]\\w*";
      static constexpr std::string_view kIdent3 = "[a-zA-Z_][a-zA-Z0-9_]*";
      static constexpr std::string_view kIdent4 = "[A-Za-z_][A-Za-z0-9_]*";

      if (p.substr(pos).rfind(kIdent1, 0) == 0) pos += kIdent1.size();
      else if (p.substr(pos).rfind(kIdent2, 0) == 0) pos += kIdent2.size();
      else if (p.substr(pos).rfind(kIdent3, 0) == 0) pos += kIdent3.size();
      else if (p.substr(pos).rfind(kIdent4, 0) == 0) pos += kIdent4.size();
      else return;

      if (wrapped) {
        if (pos >= p.size() || p[pos] != ')') return;
        ++pos;
      }
      if (pos < p.size() && (p[pos] == '?' || p[pos] == '*' || p[pos] == '+')) return;

      info.has_ident_prefix = true;

      // Optional trailing \b after identifier
      if (pos + 2 <= p.size() && p.substr(pos, 2) == "\\b") pos += 2;

      // Check for horizontal whitespace class [ \t\f] or [ \t]
      static constexpr std::string_view kWs1 = "[ \\t\\f]";
      static constexpr std::string_view kWs2 = "[ \\t]";
      bool skipped_ws_star = false;
      if (p.substr(pos).rfind(kWs1, 0) == 0) {
        pos += kWs1.size();
        if (pos < p.size() && p[pos] == '+') {
          info.ident_follow_require_space = true;
          return;
        }
        if (pos < p.size() && p[pos] == '*') {
          ++pos;
          skipped_ws_star = true;
        } else {
          return;
        }
      } else if (p.substr(pos).rfind(kWs2, 0) == 0) {
        pos += kWs2.size();
        if (pos < p.size() && p[pos] == '+') {
          info.ident_follow_require_space = true;
          return;
        }
        if (pos < p.size() && p[pos] == '*') {
          ++pos;
          skipped_ws_star = true;
        } else {
          return;
        }
      }

      // Now check if the next mandatory token is a single non-word, non-space ASCII literal char (optionally in (...) )
      if (pos >= p.size()) return;
      size_t qpos = pos;
      bool in_paren = false;
      if (p[qpos] == '(') {
        size_t close = findMatchingParen(p, qpos);
        if (close == std::string_view::npos) return;
        // Make sure closing paren is not followed by ?, *, {0
        if (close + 1 < p.size() && (p[close + 1] == '?' || p[close + 1] == '*' || p[close + 1] == '{')) return;
        // Make sure no '|' inside group
        List<std::pair<size_t, size_t>> inner_br;
        splitTopLevelAlternation(p, qpos + 1, close, inner_br);
        if (inner_br.size() > 1) return;
        ++qpos;
        if (qpos + 1 < close && p[qpos] == '?' && p[qpos + 1] == ':') qpos += 2;
        else if (qpos < close && p[qpos] == '?') return;
        in_paren = true;
      }

      unsigned char ch = 0;
      if (qpos < p.size() && p[qpos] == '\\' && qpos + 1 < p.size()) {
        uint8_t tmp[256] {};
        size_t next = qpos;
        EscapeKind ek = parseEscape(p, next, ch, tmp, false, false);
        if (ek != EscapeKind::LITERAL_BYTE) return;
        qpos = next;
      } else if (qpos < p.size() && p[qpos] != '[' && p[qpos] != '.' && p[qpos] != '(' && p[qpos] != ')'
                 && p[qpos] != '^' && p[qpos] != '$' && p[qpos] != '|') {
        ch = static_cast<unsigned char>(p[qpos++]);
      } else {
        return;
      }

      // Must not be followed by ?, *, or {0
      if (qpos < p.size() && (p[qpos] == '?' || p[qpos] == '*' || p[qpos] == '{')) return;
      (void)in_paren;

      // ch must be ASCII, NOT a word char, and NOT a horizontal space char (if skipped_ws_star)
      if (ch < 128 && !isAsciiWordByte(ch) && !(skipped_ws_star && (ch == ' ' || ch == '\t' || ch == '\f'))) {
        if (!skipped_ws_star && (ch == ' ' || ch == '\t' || ch == '\f')) {
          info.ident_follow_require_space = true;
        } else {
          info.ident_follow_char = static_cast<char>(ch);
          info.ident_follow_allow_space = skipped_ws_star;
        }
      }
    }

    // Thompson NFA construction followed by eager subset construction (capped at kMaxStates).
    struct NfaState {
      enum Kind : uint8_t { SPLIT, CHAR_CLASS, MATCH };
      Kind kind {SPLIT};
      int out1 {-1};
      int out2 {-1};
      uint64_t class_lo {0}; // bytes 0..63
      uint64_t class_hi {0}; // bytes 64..127
    };

    struct NfaBuilder {
      List<NfaState> states;
      bool valid {true};

      int addState(NfaState::Kind k, int o1 = -1, int o2 = -1) {
        int id = static_cast<int>(states.size());
        NfaState s;
        s.kind = k;
        s.out1 = o1;
        s.out2 = o2;
        states.push_back(s);
        return id;
      }

      int addClassState(const uint8_t mask[256]) {
        int id = addState(NfaState::CHAR_CLASS);
        uint64_t lo = 0, hi = 0;
        for (int b = 0; b < 64; ++b) {
          if (mask[b]) lo |= (1ULL << b);
        }
        for (int b = 64; b < 128; ++b) {
          if (mask[b]) hi |= (1ULL << (b - 64));
        }
        states[id].class_lo = lo;
        states[id].class_hi = hi;
        return id;
      }

      struct Frag {
        int start {-1};
        List<int*> outs; // indices stored as (state_idx * 2 + slot)
      };

      struct FragIdx {
        int start {-1};
        List<int> out_slots; // state_id * 2 + (0 for out1, 1 for out2)
      };

      void patch(const List<int>& slots, int target) {
        for (int s : slots) {
          int st = s >> 1;
          if ((s & 1) == 0) states[st].out1 = target;
          else states[st].out2 = target;
        }
      }

      static List<int> appendSlots(List<int> a, const List<int>& b) {
        a.insert(a.end(), b.begin(), b.end());
        return a;
      }

      // Check if an alternation of branches is guaranteed prefix-safe (longest-match == leftmost-first)
      static bool isAlternationOrderSafe(std::string_view p, const List<std::pair<size_t, size_t>>& branches) {
        if (branches.size() <= 1) return true;

        // Check 1: Pairwise disjoint first-byte sets (and none nullable) — covers (?:[^"\\]|\\.)*!
        uint8_t union_first[256] {};
        bool all_disjoint = true;
        for (const auto& [bs, be] : branches) {
          SubAnalysis sa = analyzeSubRange(p, bs, be, false, 0);
          if (!sa.ok || sa.can_match_empty) {
            all_disjoint = false;
            break;
          }
          for (int b = 0; b < 256; ++b) {
            if (sa.first_bytes[b] && union_first[b]) {
              all_disjoint = false;
              break;
            }
          }
          if (!all_disjoint) break;
          mergeMask(union_first, sa.first_bytes);
        }
        if (all_disjoint) return true;

        // Check 2: Every branch is either an exact literal or (only for the last branch) a single char class,
        // and no earlier literal is a strict prefix of any later literal.
        List<U8String> literals;
        for (size_t idx = 0; idx < branches.size(); ++idx) {
          const auto& [bs, be] = branches[idx];
          SubAnalysis sa = analyzeSubRange(p, bs, be, false, 0);
          if (!sa.ok || sa.can_match_empty) return false;
          if (sa.exact_literal) {
            // Ensure no earlier literal is a strict prefix of this literal
            for (const U8String& prev : literals) {
              if (prev.size() < sa.literal_prefix.size()
                  && sa.literal_prefix.compare(0, prev.size(), prev) == 0) {
                return false;
              }
            }
            literals.push_back(sa.literal_prefix);
          } else if (idx + 1 == branches.size() && bs < be && p[bs] == '[') {
            size_t tmp_pos = bs;
            uint8_t dummy[256] {};
            bool dummy_ascii = true;
            if (parseCharClass(p, tmp_pos, dummy, false, dummy_ascii) && tmp_pos == be) {
              // Last branch is single char class: no earlier branch can be a strict prefix of a 1-char match!
              continue;
            }
            return false;
          } else {
            return false;
          }
        }
        return true;
      }

      FragIdx cloneSubExpr(std::string_view p, size_t start, size_t end, int depth) {
        return buildExpr(p, start, end, depth);
      }

      FragIdx buildExpr(std::string_view p, size_t start, size_t end, int depth) {
        if (!valid || depth > 24 || states.size() > 1024) {
          valid = false;
          return {};
        }
        List<std::pair<size_t, size_t>> branches;
        splitTopLevelAlternation(p, start, end, branches);
        if (branches.size() > 1) {
          if (!isAlternationOrderSafe(p, branches)) {
            valid = false;
            return {};
          }
          FragIdx acc = buildSeq(p, branches[0].first, branches[0].second, depth + 1);
          if (!valid) return {};
          for (size_t b = 1; b < branches.size(); ++b) {
            FragIdx rhs = buildSeq(p, branches[b].first, branches[b].second, depth + 1);
            if (!valid) return {};
            int sp = addState(NfaState::SPLIT, acc.start, rhs.start);
            acc.start = sp;
            acc.out_slots = appendSlots(std::move(acc.out_slots), rhs.out_slots);
          }
          return acc;
        }
        return buildSeq(p, start, end, depth);
      }

      FragIdx buildAtom(std::string_view p, size_t& pos, size_t end, int depth, size_t& atom_start_out, size_t& atom_end_out) {
        atom_start_out = pos;
        char c = p[pos];
        if (c == '^' || c == '$') {
          valid = false; // Interior anchors not supported
          return {};
        }
        if (c == '\\') {
          unsigned char lit = 0;
          uint8_t cls[256] {};
          EscapeKind ek = parseEscape(p, pos, lit, cls, false, false);
          atom_end_out = pos;
          if (ek == EscapeKind::LITERAL_BYTE) {
            if (lit >= 128) { valid = false; return {}; }
            int st = addClassState(cls);
            return {st, {st * 2}};
          }
          if (ek == EscapeKind::CHAR_CLASS) {
            int st = addClassState(cls);
            return {st, {st * 2}};
          }
          valid = false;
          return {};
        }
        if (c == '.') {
          ++pos;
          atom_end_out = pos;
          uint8_t cls[256] {};
          for (int b = 0; b < 128; ++b) cls[b] = 1;
          cls['\n'] = 0;
          int st = addClassState(cls);
          return {st, {st * 2}};
        }
        if (c == '[') {
          uint8_t cls[256] {};
          bool ascii_safe = true;
          if (!parseCharClass(p, pos, cls, false, ascii_safe)) {
            valid = false;
            return {};
          }
          atom_end_out = pos;
          int st = addClassState(cls);
          return {st, {st * 2}};
        }
        if (c == '(') {
          size_t close = findMatchingParen(p, pos);
          if (close == std::string_view::npos || close >= end) {
            valid = false;
            return {};
          }
          size_t body = pos + 1;
          if (body < close && p[body] == '?') {
            if (body + 1 < close && p[body + 1] == ':') {
              body += 2;
            } else {
              valid = false; // lookahead, lookbehind, flags
              return {};
            }
          }
          pos = close + 1;
          atom_end_out = pos;
          return buildExpr(p, body, close, depth + 1);
        }
        if (c == ')' || c == '*' || c == '+' || c == '?' || c == '|') {
          valid = false;
          return {};
        }
        unsigned char b = static_cast<unsigned char>(c);
        if (b >= 128) {
          valid = false;
          return {};
        }
        ++pos;
        atom_end_out = pos;
        uint8_t cls[256] {};
        cls[b] = 1;
        int st = addClassState(cls);
        return {st, {st * 2}};
      }

      FragIdx buildSeq(std::string_view p, size_t start, size_t end, int depth) {
        if (start >= end) {
          int sp = addState(NfaState::SPLIT);
          return {sp, {sp * 2}};
        }
        bool has_acc = false;
        FragIdx acc;
        size_t pos = start;
        while (pos < end && valid) {
          size_t atom_s = pos, atom_e = pos;
          FragIdx atom = buildAtom(p, pos, end, depth, atom_s, atom_e);
          if (!valid) return {};

          QuantInfo q = parseQuantifier(p, pos);
          if (q.lazy_or_possessive) {
            valid = false;
            return {};
          }
          if (q.has_quant) {
            if (q.min_rep > 16 || (q.max_rep >= 0 && q.max_rep > 16)) {
              valid = false;
              return {};
            }
            if (q.min_rep == 0 && q.max_rep == -1) {
              // atom*
              int sp = addState(NfaState::SPLIT, atom.start, -1);
              patch(atom.out_slots, sp);
              atom = {sp, {sp * 2 + 1}};
            } else if (q.min_rep == 1 && q.max_rep == -1) {
              // atom+
              int sp = addState(NfaState::SPLIT, atom.start, -1);
              patch(atom.out_slots, sp);
              atom = {atom.start, {sp * 2 + 1}};
            } else if (q.min_rep == 0 && q.max_rep == 1) {
              // atom?
              int sp = addState(NfaState::SPLIT, atom.start, -1);
              atom.out_slots.push_back(sp * 2 + 1);
              atom.start = sp;
            } else {
              // {m, n} or {m,}
              FragIdx rep;
              bool rep_init = false;
              auto appendFrag = [&](FragIdx next_f) {
                if (!rep_init) {
                  rep = std::move(next_f);
                  rep_init = true;
                } else {
                  patch(rep.out_slots, next_f.start);
                  rep.out_slots = std::move(next_f.out_slots);
                }
              };
              for (int k = 0; k < q.min_rep; ++k) {
                if (k == 0) {
                  appendFrag(std::move(atom));
                } else {
                  size_t ts = atom_s, te = atom_e;
                  size_t ptmp = atom_s;
                  appendFrag(buildAtom(p, ptmp, atom_e, depth + 1, ts, te));
                  if (!valid) return {};
                }
              }
              if (q.max_rep < 0) {
                // + star tail
                size_t ts = atom_s, te = atom_e;
                size_t ptmp = atom_s;
                FragIdx tail = (q.min_rep == 0) ? std::move(atom)
                  : buildAtom(p, ptmp, atom_e, depth + 1, ts, te);
                if (!valid) return {};
                int sp = addState(NfaState::SPLIT, tail.start, -1);
                patch(tail.out_slots, sp);
                appendFrag({sp, {sp * 2 + 1}});
              } else {
                for (int k = q.min_rep; k < q.max_rep; ++k) {
                  size_t ts = atom_s, te = atom_e;
                  size_t ptmp = atom_s;
                  FragIdx opt = (k == 0 && q.min_rep == 0) ? std::move(atom)
                    : buildAtom(p, ptmp, atom_e, depth + 1, ts, te);
                  if (!valid) return {};
                  int sp = addState(NfaState::SPLIT, opt.start, -1);
                  opt.out_slots.push_back(sp * 2 + 1);
                  opt.start = sp;
                  appendFrag(std::move(opt));
                }
              }
              if (!rep_init) {
                int sp = addState(NfaState::SPLIT);
                rep = {sp, {sp * 2}};
              }
              atom = std::move(rep);
            }
          }

          if (!has_acc) {
            acc = std::move(atom);
            has_acc = true;
          } else {
            patch(acc.out_slots, atom.start);
            acc.out_slots = std::move(atom.out_slots);
          }
        }
        return acc;
      }
    };
  } // namespace

  void KeywordTable::configure(bool case_insensitive, std::string_view extra_word_chars) {
    m_case_insensitive_ = case_insensitive;
    m_has_custom_word_chars_ = !extra_word_chars.empty();
    std::memset(m_start_mask_, 0, 256);
    std::memset(m_cont_mask_, 0, 256);
    for (int c = 'a'; c <= 'z'; ++c) { m_start_mask_[c] = 1; m_cont_mask_[c] = 1; }
    for (int c = 'A'; c <= 'Z'; ++c) { m_start_mask_[c] = 1; m_cont_mask_[c] = 1; }
    for (int c = '0'; c <= '9'; ++c) { m_cont_mask_[c] = 1; }
    m_start_mask_['_'] = 1;
    m_cont_mask_['_'] = 1;
    for (char ch : extra_word_chars) {
      unsigned char b = static_cast<unsigned char>(ch);
      m_start_mask_[b] = 1;
      m_cont_mask_[b] = 1;
    }
  }

  uint64_t KeywordTable::hashWord(std::string_view sv, bool ci) {
    uint64_t h = 14695981039346656037ULL;
    for (char ch : sv) {
      unsigned char b = static_cast<unsigned char>(ch);
      if (ci) b = toLowerAscii(b);
      h ^= b;
      h *= 1099511628211ULL;
    }
    return h;
  }

  bool KeywordTable::equalsWord(std::string_view a, std::string_view b, bool ci) {
    if (a.size() != b.size()) return false;
    if (!ci) return std::memcmp(a.data(), b.data(), a.size()) == 0;
    for (size_t i = 0; i < a.size(); ++i) {
      if (toLowerAscii(static_cast<unsigned char>(a[i])) != toLowerAscii(static_cast<unsigned char>(b[i]))) {
        return false;
      }
    }
    return true;
  }

  void KeywordTable::addWord(std::string_view word, int32_t style_id) {
    if (word.empty()) return;
    // Ensure word characters are recognized by start/cont masks
    unsigned char first = static_cast<unsigned char>(word[0]);
    m_start_mask_[first] = 1;
    if (m_case_insensitive_) {
      if (first >= 'A' && first <= 'Z') m_start_mask_[toLowerAscii(first)] = 1;
      else if (first >= 'a' && first <= 'z') m_start_mask_[toUpperAscii(first)] = 1;
    }
    for (char ch : word) {
      unsigned char b = static_cast<unsigned char>(ch);
      m_cont_mask_[b] = 1;
      if (m_case_insensitive_) {
        if (b >= 'A' && b <= 'Z') m_cont_mask_[toLowerAscii(b)] = 1;
        else if (b >= 'a' && b <= 'z') m_cont_mask_[toUpperAscii(b)] = 1;
      }
      if (!isAsciiWordByte(b)) {
        m_has_custom_word_chars_ = true;
      }
    }
    // Deduplicate: first added wins
    uint64_t h = hashWord(word, m_case_insensitive_);
    for (const Entry& e : m_entries_) {
      if (e.hash == h && equalsWord(e.word, word, m_case_insensitive_)) {
        return;
      }
    }
    m_entries_.push_back(Entry{U8String(word), style_id, h});
  }

  void KeywordTable::finalize() {
    m_count_ = m_entries_.size();
    if (m_count_ == 0) {
      m_slots_.clear();
      m_mask_ = 0;
      return;
    }
    m_min_len_ = m_entries_[0].word.size();
    m_max_len_ = m_entries_[0].word.size();
    for (const Entry& e : m_entries_) {
      m_min_len_ = std::min(m_min_len_, e.word.size());
      m_max_len_ = std::max(m_max_len_, e.word.size());
    }
    size_t cap = 16;
    while (cap < m_count_ * 3) cap <<= 1;
    m_slots_.assign(cap, -1);
    m_mask_ = cap - 1;
    for (size_t i = 0; i < m_entries_.size(); ++i) {
      size_t slot = static_cast<size_t>(m_entries_[i].hash) & m_mask_;
      while (m_slots_[slot] != -1) {
        slot = (slot + 1) & m_mask_;
      }
      m_slots_[slot] = static_cast<int32_t>(i);
    }
  }

  void KeywordTable::populateFirstBytes(uint8_t first_bytes[256]) const {
    for (const Entry& e : m_entries_) {
      if (!e.word.empty()) {
        setByte(first_bytes, static_cast<unsigned char>(e.word[0]), m_case_insensitive_);
      }
    }
  }

  int32_t KeywordTable::matchAt(std::string_view text, size_t pos, bool enforce_ascii_bailout, int32_t& out_style_id) const {
    if (m_count_ == 0 || pos >= text.size()) return 0;
    const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());
    const size_t len = text.size();

    // Check left word boundary
    if (pos > 0) {
      unsigned char prev = raw[pos - 1];
      if (enforce_ascii_bailout && prev >= 128) return TokenDfa::kBailout;
      if (m_cont_mask_[prev]) return 0;
    }

    size_t end = pos;
    while (end < len && m_cont_mask_[raw[end]]) {
      ++end;
    }
    if (enforce_ascii_bailout && end < len && raw[end] >= 128) {
      return TokenDfa::kBailout;
    }
    const size_t wlen = end - pos;
    if (wlen < m_min_len_ || wlen > m_max_len_) return 0;

    std::string_view word(text.data() + pos, wlen);
    const uint64_t h = hashWord(word, m_case_insensitive_);
    size_t slot = static_cast<size_t>(h) & m_mask_;
    while (true) {
      int32_t idx = m_slots_[slot];
      if (idx < 0) return 0;
      const Entry& e = m_entries_[static_cast<size_t>(idx)];
      if (e.hash == h && equalsWord(e.word, word, m_case_insensitive_)) {
        out_style_id = e.style_id;
        return static_cast<int32_t>(wlen);
      }
      slot = (slot + 1) & m_mask_;
    }
  }

  bool TokenDfa::compile(std::string_view pattern) {
    m_valid_ = false;
    m_anchor_line_start_ = false;
    m_anchor_line_end_ = false;
    m_anchor_word_start_ = false;
    m_anchor_word_end_ = false;
    m_uses_ascii_word_boundary_ = false;
    m_bailout_on_non_ascii_ = true;
    m_trans_.clear();
    m_accept_.clear();

    if (pattern.empty() || hasInlineFlags(pattern) || detectGAnchor(pattern)) {
      return false;
    }

    // Peel leading anchors (^ and \b) and trailing anchors ($ and \b) if there is no top-level '|'
    // OR peel leading/trailing anchors only when there's a single top-level sequence.
    size_t start = 0;
    size_t end = pattern.size();
    {
      List<std::pair<size_t, size_t>> top_branches;
      splitTopLevelAlternation(pattern, start, end, top_branches);
      if (top_branches.size() == 1) {
        while (start < end) {
          if (pattern[start] == '^') {
            m_anchor_line_start_ = true;
            ++start;
          } else if (start + 2 <= end && pattern[start] == '\\' && pattern[start + 1] == 'b') {
            m_anchor_word_start_ = true;
            m_uses_ascii_word_boundary_ = true;
            start += 2;
          } else {
            break;
          }
        }
        while (end > start) {
          if (pattern[end - 1] == '$' && (end < 2 || pattern[end - 2] != '\\')) {
            m_anchor_line_end_ = true;
            --end;
          } else if (end >= start + 2 && pattern[end - 2] == '\\' && pattern[end - 1] == 'b'
                     && (end < start + 3 || pattern[end - 3] != '\\')) {
            m_anchor_word_end_ = true;
            m_uses_ascii_word_boundary_ = true;
            end -= 2;
          } else {
            break;
          }
        }
      }
    }
    if (start >= end) {
      return false; // Empty-only pattern: let Oniguruma handle
    }

    NfaBuilder builder;
    NfaBuilder::FragIdx root = builder.buildExpr(pattern, start, end, 0);
    if (!builder.valid || root.start < 0) {
      return false;
    }
    int match_state = builder.addState(NfaState::MATCH);
    builder.patch(root.out_slots, match_state);

    // Pre-determinize NFA -> flat ASCII DFA (capped at kMaxStates)
    const size_t nfa_n = builder.states.size();
    List<uint8_t> visited(nfa_n, 0);

    auto epsilonClosure = [&](const List<int>& seeds) -> List<int> {
      std::fill(visited.begin(), visited.end(), 0);
      List<int> stack = seeds;
      List<int> closure;
      for (int s : seeds) {
        if (s >= 0 && !visited[s]) {
          visited[s] = 1;
        }
      }
      while (!stack.empty()) {
        int s = stack.back();
        stack.pop_back();
        if (s < 0) continue;
        const NfaState& st = builder.states[s];
        if (st.kind == NfaState::SPLIT) {
          if (st.out1 >= 0 && !visited[st.out1]) {
            visited[st.out1] = 1;
            stack.push_back(st.out1);
          }
          if (st.out2 >= 0 && !visited[st.out2]) {
            visited[st.out2] = 1;
            stack.push_back(st.out2);
          }
        } else {
          closure.push_back(s);
        }
      }
      std::sort(closure.begin(), closure.end());
      return closure;
    };

    std::map<List<int>, uint16_t> state_map;
    List<List<int>> dfa_sets;
    dfa_sets.reserve(kMaxStates);
    std::queue<uint16_t> work;

    List<int> init_set = epsilonClosure({root.start});
    state_map.emplace(init_set, 0);
    dfa_sets.push_back(std::move(init_set));
    work.push(0);

    m_trans_.clear();
    m_accept_.clear();

    while (!work.empty()) {
      uint16_t sid = work.front();
      work.pop();

      const size_t base = static_cast<size_t>(sid) * 128;
      if (m_trans_.size() < base + 128) {
        m_trans_.resize(base + 128, kDeadState);
        m_accept_.resize(sid + 1, 0);
      }

      const List<int> cur_set = dfa_sets[sid];
      bool is_acc = false;
      for (int ns : cur_set) {
        if (builder.states[ns].kind == NfaState::MATCH) {
          is_acc = true;
          break;
        }
      }
      m_accept_[sid] = is_acc ? 1 : 0;

      // Compute transitions for each ASCII byte 0..127
      List<int> next_seeds;
      for (int b = 0; b < 128; ++b) {
        next_seeds.clear();
        const uint64_t bit = (b < 64) ? (1ULL << b) : (1ULL << (b - 64));
        for (int ns : cur_set) {
          const NfaState& st = builder.states[ns];
          if (st.kind != NfaState::CHAR_CLASS) continue;
          uint64_t word = (b < 64) ? st.class_lo : st.class_hi;
          if ((word & bit) != 0 && st.out1 >= 0) {
            next_seeds.push_back(st.out1);
          }
        }
        if (next_seeds.empty()) {
          m_trans_[base + b] = kDeadState;
          continue;
        }
        List<int> next_closure = epsilonClosure(next_seeds);
        auto it = state_map.find(next_closure);
        uint16_t next_id;
        if (it == state_map.end()) {
          if (dfa_sets.size() >= kMaxStates) {
            // Too many DFA states -> fall back cleanly to Oniguruma
            m_trans_.clear();
            m_accept_.clear();
            return false;
          }
          next_id = static_cast<uint16_t>(dfa_sets.size());
          state_map.emplace(next_closure, next_id);
          dfa_sets.push_back(std::move(next_closure));
          work.push(next_id);
        } else {
          next_id = it->second;
        }
        m_trans_[base + b] = next_id;
      }
    }

    m_start_state_ = 0;
    m_num_states_ = static_cast<uint16_t>(dfa_sets.size());
    // Reject if start state itself accepts empty (let Oniguruma handle nullable rules)
    if (m_accept_[0]) {
      return false;
    }
    m_valid_ = true;
    return true;
  }

  int32_t TokenDfa::matchAt(std::string_view text, size_t pos) const {
    if (!m_valid_ || pos >= text.size()) return kNoMatch;
    if (m_anchor_line_start_ && pos != 0) return kNoMatch;

    const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());
    const size_t len = text.size();

    if (m_anchor_word_start_) {
      unsigned char cur = raw[pos];
      if (cur >= 128) return kBailout;
      bool prev_word = false;
      if (pos > 0) {
        if (raw[pos - 1] >= 128) return kBailout;
        prev_word = isAsciiWordByte(raw[pos - 1]);
      }
      if (prev_word == isAsciiWordByte(cur)) {
        return kNoMatch;
      }
    }

    uint16_t state = m_start_state_;
    size_t p = pos;
    size_t last_accept_end = 0;
    bool found_accept = false;

    const uint16_t* trans = m_trans_.data();
    const uint8_t* accept = m_accept_.data();

    while (p < len) {
      unsigned char b = raw[p];
      if (b >= 128) {
        return kBailout;
      }
      uint16_t next = trans[static_cast<size_t>(state) * 128 + b];
      if (next == kDeadState) {
        break;
      }
      state = next;
      ++p;
      if (accept[state]) {
        // Check end anchors on candidate accept position
        bool end_ok = true;
        if (m_anchor_line_end_ && p != len) {
          end_ok = false;
        }
        if (end_ok && m_anchor_word_end_) {
          bool cur_word = isAsciiWordByte(raw[p - 1]);
          bool next_word = false;
          if (p < len) {
            if (raw[p] >= 128) return kBailout;
            next_word = isAsciiWordByte(raw[p]);
          }
          if (cur_word == next_word) {
            end_ok = false;
          }
        }
        if (end_ok) {
          last_accept_end = p;
          found_accept = true;
        }
      }
    }

    if (!found_accept) return kNoMatch;
    return static_cast<int32_t>(last_accept_end - pos);
  }

  void RegexStaticInfo::setAllFirstBytes() {
    std::memset(first_bytes, 1, 256);
  }

  RegexStaticInfo analyzeRegexStatic(std::string_view pattern) {
    RegexStaticInfo info;
    if (pattern.empty()) {
      info.analyzed = false;
      info.can_match_empty = true;
      info.setAllFirstBytes();
      return info;
    }

    info.has_g_anchor = detectGAnchor(pattern);
    info.case_insensitive = hasInlineFlags(pattern);

    // Quick check for single-char catch-all rules: ., [\S\s], [\s\S]
    if (pattern == "." || pattern == "[\\S\\s]" || pattern == "[\\s\\S]"
        || pattern == "(?:[\\S\\s])" || pattern == "(?:[\\s\\S])") {
      info.analyzed = true;
      info.is_any_single_char = true;
      info.setAllFirstBytes();
      return info;
    }

    // Check keyword alternation \b(?:w1|w2|...)\b or \b(w1|w2|...)\b
    if (!info.case_insensitive && tryExtractKeywordAlternation(pattern, info.extracted_keywords, info.keyword_capture_group)) {
      info.is_keyword_alternation = true;
      info.needs_word_start = true;
    }

    // Check top-level leading anchors
    List<std::pair<size_t, size_t>> top_branches;
    splitTopLevelAlternation(pattern, 0, pattern.size(), top_branches);
    if (top_branches.size() == 1) {
      size_t p = 0;
      if (p < pattern.size() && pattern[p] == '^') {
        info.needs_line_start = true;
        ++p;
      } else if (p + 2 <= pattern.size() && pattern[p] == '\\' && pattern[p + 1] == 'A') {
        info.needs_line_start = true;
        p += 2;
      }
      if (p + 2 <= pattern.size() && pattern[p] == '\\' && pattern[p + 1] == 'b') {
        info.needs_word_start = true;
      }
    }

    SubAnalysis sa = analyzeSubRange(pattern, 0, pattern.size(), info.case_insensitive, 0);
    info.analyzed = sa.ok;
    info.can_match_empty = sa.can_match_empty;
    std::memcpy(info.first_bytes, sa.first_bytes, 256);
    if (!info.case_insensitive && sa.ok) {
      info.req_ascii[0] = sa.req_ascii[0];
      info.req_ascii[1] = sa.req_ascii[1];
      info.literal_prefix = sa.literal_prefix;
      info.exact_literal = sa.exact_literal && !info.needs_line_start && !info.needs_word_start;
    }

    // Extract per-branch required literals (for State-Only boundary skip filter)
    if (!info.case_insensitive && sa.ok && !sa.can_match_empty) {
      bool all_have_lit = true;
      List<U8String> br_lits;
      for (const auto& [bs, be] : top_branches) {
        SubAnalysis bsa = analyzeSubRange(pattern, bs, be, false, 0);
        if (!bsa.ok || bsa.can_match_empty || bsa.literal_prefix.empty()) {
          all_have_lit = false;
          break;
        }
        br_lits.push_back(std::move(bsa.literal_prefix));
      }
      if (all_have_lit && !br_lits.empty()) {
        info.branch_required_literals = std::move(br_lits);
      }
    }

    // Detect leading identifier + follow hint for multi-capture Tier 2 rules
    if (sa.ok && !info.is_keyword_alternation && info.literal_prefix.empty()) {
      detectIdentFollowHint(pattern, info);
    }

    return info;
  }

  bool containsAnyLiteral(std::string_view text, const List<U8String>& literals, const uint8_t first_mask[256]) {
    if (text.empty() || literals.empty()) return false;
    const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());
    const size_t len = text.size();

    // Fast path: 1 literal (uses glibc/libSystem NEON-optimized memchr!)
    if (literals.size() == 1) {
      const U8String& lit = literals[0];
      const size_t llen = lit.size();
      if (llen > len) return false;
      const char first = lit[0];
      if (llen == 1) {
        return std::memchr(text.data(), static_cast<unsigned char>(first), len) != nullptr;
      }
      const char* cur = text.data();
      const char* end = text.data() + len - llen + 1;
      while (cur < end) {
        const void* found = std::memchr(cur, static_cast<unsigned char>(first), static_cast<size_t>(end - cur));
        if (found == nullptr) return false;
        const char* p = static_cast<const char*>(found);
        if (std::memcmp(p + 1, lit.data() + 1, llen - 1) == 0) return true;
        cur = p + 1;
      }
      return false;
    }

    // General path: tight first-byte mask loop
    for (size_t i = 0; i < len; ++i) {
      if (!first_mask[raw[i]]) continue;
      for (const U8String& lit : literals) {
        const size_t llen = lit.size();
        if (raw[i] == static_cast<unsigned char>(lit[0])
            && i + llen <= len
            && (llen == 1 || std::memcmp(text.data() + i + 1, lit.data() + 1, llen - 1) == 0)) {
          return true;
        }
      }
    }
    return false;
  }

  bool containsAnyByteInMask(std::string_view text, const uint8_t mask[256]) {
    const unsigned char* raw = reinterpret_cast<const unsigned char*>(text.data());
    const size_t len = text.size();
    for (size_t i = 0; i < len; ++i) {
      if (mask[raw[i]]) return true;
    }
    return false;
  }

} // namespace NS_SWEETLINE
