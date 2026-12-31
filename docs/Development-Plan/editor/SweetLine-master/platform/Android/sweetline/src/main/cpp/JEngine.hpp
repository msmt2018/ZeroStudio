#ifndef SWEETLINE_JENGINE_HPP
#define SWEETLINE_JENGINE_HPP

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <jni.h>
#include <string>
#include <string_view>
#include <utility>
#include <vector>
#include "sweetline/sweetline.h"

namespace sweetline_jni {

using namespace NS_SWEETLINE;

inline JavaVM*& globalJavaVm() {
  static JavaVM* jvm = nullptr;
  return jvm;
}

/// Acquire a JNIEnv for the current thread, attaching if the thread is not yet attached.
inline JNIEnv* acquireJniEnv(bool& did_attach) {
  did_attach = false;
  JavaVM* jvm = globalJavaVm();
  if (jvm == nullptr) {
    return nullptr;
  }
  JNIEnv* env = nullptr;
  jint status = jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
  if (status == JNI_OK) {
    return env;
  }
  if (status == JNI_EDETACHED) {
#ifdef __ANDROID__
    jint attach_res = jvm->AttachCurrentThread(&env, nullptr);
#else
    jint attach_res = jvm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr);
#endif
    if (attach_res == JNI_OK) {
      did_attach = true;
      return env;
    }
  }
  return nullptr;
}

/// Detach the current thread if it was attached by acquireJniEnv.
inline void releaseJniEnv(bool did_attach) {
  if (did_attach && globalJavaVm() != nullptr) {
    globalJavaVm()->DetachCurrentThread();
  }
}

/// Reference-counted holder bridging C++ SharedPtr lifetimes to opaque jlong handles.
template <typename T>
struct PtrHolder {
  SharedPtr<T> ptr;

  explicit PtrHolder(SharedPtr<T> value) : ptr(std::move(value)) {}
};

template <typename T>
inline jlong toHandle(SharedPtr<T> ptr) {
  if (ptr == nullptr) {
    return 0;
  }
  return reinterpret_cast<jlong>(new PtrHolder<T>(std::move(ptr)));
}

template <typename T, typename... Args>
inline jlong makeHandle(Args&&... args) {
  return toHandle(makeSharedPtr<T>(std::forward<Args>(args)...));
}

template <typename T>
inline SharedPtr<T> fromHandle(jlong handle) {
  if (handle == 0) {
    return nullptr;
  }
  auto* holder = reinterpret_cast<PtrHolder<T>*>(handle);
  return holder->ptr;
}

template <typename T>
inline void deleteHandle(jlong handle) {
  if (handle == 0) {
    return;
  }
  auto* holder = reinterpret_cast<PtrHolder<T>*>(handle);
  delete holder;
}

/// Convert a Java UTF-16 jstring into standard UTF-8 inside a caller-owned buffer.
inline void jstringToUtf8Into(JNIEnv* env, jstring jstr, U8String& out) {
  out.clear();
  if (jstr == nullptr) {
    return;
  }
  const jsize len = env->GetStringLength(jstr);
  if (len <= 0) {
    return;
  }
  const jchar* chars = env->GetStringChars(jstr, nullptr);
  if (chars == nullptr) {
    return;
  }
  out.reserve(static_cast<size_t>(len));
  for (jsize i = 0; i < len; ++i) {
    uint32_t cp = chars[i];
    if (cp < 0x80U) {
      out.push_back(static_cast<char>(cp));
    } else if (cp < 0x800U) {
      out.push_back(static_cast<char>(0xC0U | (cp >> 6)));
      out.push_back(static_cast<char>(0x80U | (cp & 0x3FU)));
    } else if (cp >= 0xD800U && cp <= 0xDBFFU) {
      if (i + 1 < len && chars[i + 1] >= 0xDC00U && chars[i + 1] <= 0xDFFFU) {
        const uint32_t low = chars[++i];
        cp = 0x10000U + (((cp - 0xD800U) << 10) | (low - 0xDC00U));
        out.push_back(static_cast<char>(0xF0U | (cp >> 18)));
        out.push_back(static_cast<char>(0x80U | ((cp >> 12) & 0x3FU)));
        out.push_back(static_cast<char>(0x80U | ((cp >> 6) & 0x3FU)));
        out.push_back(static_cast<char>(0x80U | (cp & 0x3FU)));
      } else {
        out.append("\xEF\xBF\xBD", 3);
      }
    } else if (cp >= 0xDC00U && cp <= 0xDFFFU) {
      out.append("\xEF\xBF\xBD", 3);
    } else {
      out.push_back(static_cast<char>(0xE0U | (cp >> 12)));
      out.push_back(static_cast<char>(0x80U | ((cp >> 6) & 0x3FU)));
      out.push_back(static_cast<char>(0x80U | (cp & 0x3FU)));
    }
  }
  env->ReleaseStringChars(jstr, chars);
}

inline U8String jstringToUtf8(JNIEnv* env, jstring jstr) {
  U8String out;
  jstringToUtf8Into(env, jstr, out);
  return out;
}

/// Convert standard UTF-8 (including 4-byte supplementary code points) into a Java jstring.
inline jstring utf8ToJstring(JNIEnv* env, std::string_view utf8) {
  if (utf8.empty()) {
    const jchar empty = 0;
    return env->NewString(&empty, 0);
  }
  std::vector<jchar> out;
  out.reserve(utf8.size());
  const size_t len = utf8.size();
  size_t i = 0;
  while (i < len) {
    const unsigned char b0 = static_cast<unsigned char>(utf8[i]);
    if (b0 < 0x80U) {
      out.push_back(static_cast<jchar>(b0));
      ++i;
    } else if ((b0 & 0xE0U) == 0xC0U && i + 1 < len) {
      const unsigned char b1 = static_cast<unsigned char>(utf8[i + 1]);
      if ((b1 & 0xC0U) == 0x80U) {
        const uint32_t cp = ((b0 & 0x1FU) << 6) | (b1 & 0x3FU);
        out.push_back(static_cast<jchar>(cp));
        i += 2;
      } else {
        out.push_back(static_cast<jchar>(0xFFFDU));
        ++i;
      }
    } else if ((b0 & 0xF0U) == 0xE0U && i + 2 < len) {
      const unsigned char b1 = static_cast<unsigned char>(utf8[i + 1]);
      const unsigned char b2 = static_cast<unsigned char>(utf8[i + 2]);
      if ((b1 & 0xC0U) == 0x80U && (b2 & 0xC0U) == 0x80U) {
        const uint32_t cp = ((b0 & 0x0FU) << 12) | ((b1 & 0x3FU) << 6) | (b2 & 0x3FU);
        out.push_back(static_cast<jchar>(cp));
        i += 3;
      } else {
        out.push_back(static_cast<jchar>(0xFFFDU));
        ++i;
      }
    } else if ((b0 & 0xF8U) == 0xF0U && i + 3 < len) {
      const unsigned char b1 = static_cast<unsigned char>(utf8[i + 1]);
      const unsigned char b2 = static_cast<unsigned char>(utf8[i + 2]);
      const unsigned char b3 = static_cast<unsigned char>(utf8[i + 3]);
      if ((b1 & 0xC0U) == 0x80U && (b2 & 0xC0U) == 0x80U && (b3 & 0xC0U) == 0x80U) {
        uint32_t cp = ((b0 & 0x07U) << 18) | ((b1 & 0x3FU) << 12) | ((b2 & 0x3FU) << 6) | (b3 & 0x3FU);
        if (cp >= 0x10000U && cp <= 0x10FFFFU) {
          cp -= 0x10000U;
          out.push_back(static_cast<jchar>(0xD800U | (cp >> 10)));
          out.push_back(static_cast<jchar>(0xDC00U | (cp & 0x3FFU)));
        } else {
          out.push_back(static_cast<jchar>(0xFFFDU));
        }
        i += 4;
      } else {
        out.push_back(static_cast<jchar>(0xFFFDU));
        ++i;
      }
    } else {
      out.push_back(static_cast<jchar>(0xFFFDU));
      ++i;
    }
  }
  return env->NewString(out.data(), static_cast<jsize>(out.size()));
}

inline jobjectArray makeStringArray(JNIEnv* env, const List<U8String>& values) {
  jclass string_class = env->FindClass("java/lang/String");
  if (string_class == nullptr) {
    return nullptr;
  }
  jstring empty = utf8ToJstring(env, {});
  jobjectArray array = env->NewObjectArray(static_cast<jsize>(values.size()), string_class, empty);
  env->DeleteLocalRef(empty);
  env->DeleteLocalRef(string_class);
  if (array == nullptr) {
    return nullptr;
  }
  for (size_t i = 0; i < values.size(); ++i) {
    jstring item = utf8ToJstring(env, values[i]);
    env->SetObjectArrayElement(array, static_cast<jsize>(i), item);
    env->DeleteLocalRef(item);
  }
  return array;
}

inline void throwSyntaxCompileError(JNIEnv* env, const SyntaxCompileError& error) {
  jclass ex_class = env->FindClass("com/qiplat/sweetline/SyntaxCompileError");
  if (ex_class == nullptr) {
    return;
  }
  jmethodID ctor = env->GetMethodID(ex_class, "<init>", "(ILjava/lang/String;)V");
  if (ctor == nullptr) {
    env->DeleteLocalRef(ex_class);
    return;
  }
  jstring message = utf8ToJstring(env, error.message());
  jobject throwable = env->NewObject(ex_class, ctor, static_cast<jint>(error.code()), message);
  env->DeleteLocalRef(message);
  if (throwable != nullptr) {
    env->Throw(static_cast<jthrowable>(throwable));
    env->DeleteLocalRef(throwable);
  }
  env->DeleteLocalRef(ex_class);
}

inline uint32_t clampU32(jint v) {
  return v > 0 ? static_cast<uint32_t>(v) : 0U;
}

inline uint64_t clampU64(jlong v) {
  return v > 0 ? static_cast<uint64_t>(v) : 0ULL;
}

inline ColumnUnit toColumnUnit(jint value) {
  switch (value) {
    case 1: return ColumnUnit::UTF8_CODEPOINTS;
    case 2: return ColumnUnit::UTF16_CODE_UNITS;
    case 0:
    default: return ColumnUnit::UTF8_BYTES;
  }
}

inline HighlightMode toHighlightMode(jint value) {
  return value == 0 ? HighlightMode::EXACT : HighlightMode::APPROXIMATE;
}

inline AnalyzerConfig makeAnalyzerConfig(jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                         jint approximate_lookback, jboolean enable_indent_guides,
                                         jboolean enable_bracket_pairs) {
  AnalyzerConfig cfg;
  cfg.tab_size = tab_size > 0 ? static_cast<int32_t>(tab_size) : 4;
  cfg.max_line_bytes = clampU32(max_line_bytes);
  cfg.regex_retry_limit = clampU64(regex_retry_limit);
  cfg.approximate_lookback = clampU32(approximate_lookback);
  cfg.enable_indent_guides = enable_indent_guides == JNI_TRUE;
  cfg.enable_bracket_pairs = enable_bracket_pairs == JNI_TRUE;
  return cfg;
}

/// Scope guard keeping the cancellation atomic alive while a native call polls Budget::cancel.
struct PinnedBudget {
  SharedPtr<std::atomic<bool>> cancel_pin;
  Budget budget;

  PinnedBudget(jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle)
      : cancel_pin(fromHandle<std::atomic<bool>>(cancel_handle)) {
    budget.max_lines = clampU32(max_lines);
    budget.max_bytes = clampU32(max_bytes);
    budget.max_microseconds = clampU64(max_microseconds);
    budget.cancel = cancel_pin.get();
  }
};

/// LineSource adapter delegating to a Java com.qiplat.sweetline.LineSource implementation.
class JniLineSource : public LineSource {
public:
  JniLineSource(JNIEnv* env, jobject java_source) {
    if (env == nullptr || java_source == nullptr) {
      return;
    }
    m_source_ = env->NewGlobalRef(java_source);
    jclass cls = env->GetObjectClass(java_source);
    if (cls != nullptr) {
      m_line_count_method_ = env->GetMethodID(cls, "lineCount", "()I");
      m_read_line_method_ = env->GetMethodID(cls, "readLine", "(I)Ljava/lang/String;");
      env->DeleteLocalRef(cls);
    }
  }

  ~JniLineSource() override {
    if (m_source_ == nullptr) {
      return;
    }
    bool did_attach = false;
    JNIEnv* env = acquireJniEnv(did_attach);
    if (env != nullptr) {
      env->DeleteGlobalRef(m_source_);
    }
    m_source_ = nullptr;
    releaseJniEnv(did_attach);
  }

  JniLineSource(const JniLineSource&) = delete;
  JniLineSource& operator=(const JniLineSource&) = delete;

  bool isValid() const {
    return m_source_ != nullptr && m_line_count_method_ != nullptr && m_read_line_method_ != nullptr;
  }

  uint32_t lineCount() const override {
    if (!isValid()) {
      return 0;
    }
    bool did_attach = false;
    JNIEnv* env = acquireJniEnv(did_attach);
    if (env == nullptr || env->ExceptionCheck()) {
      releaseJniEnv(did_attach);
      return 0;
    }
    const jint count = env->CallIntMethod(m_source_, m_line_count_method_);
    const bool has_ex = env->ExceptionCheck() == JNI_TRUE;
    releaseJniEnv(did_attach);
    return (!has_ex && count > 0) ? static_cast<uint32_t>(count) : 0U;
  }

  bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const override {
    if (!isValid()) {
      return false;
    }
    bool did_attach = false;
    JNIEnv* env = acquireJniEnv(did_attach);
    if (env == nullptr || env->ExceptionCheck()) {
      releaseJniEnv(did_attach);
      return false;
    }
    auto jline = static_cast<jstring>(env->CallObjectMethod(m_source_, m_read_line_method_, static_cast<jint>(line)));
    if (env->ExceptionCheck() || jline == nullptr) {
      releaseJniEnv(did_attach);
      return false;
    }
    jstringToUtf8Into(env, jline, scratch);
    env->DeleteLocalRef(jline);
    releaseJniEnv(did_attach);
    out_view = scratch;
    return true;
  }

private:
  jobject m_source_ {nullptr};
  jmethodID m_line_count_method_ {nullptr};
  jmethodID m_read_line_method_ {nullptr};
};

/// Pack HighlightResult into flat int[].
/// Layout: [startLine, totalLineCount, exactFrontierLine, columnUnit, status, isApproximate,
///          lineCount, tokenCount, (tokenOffset, tokenCount, endState, flags)*lineCount,
///          (start, length, styleId, flags)*tokenCount]
inline jintArray packHighlightResult(JNIEnv* env, const HighlightResult& res) {
  const size_t line_count = res.lines.size();
  const size_t token_count = res.tokens.size();
  const size_t total = 8 + line_count * 4 + token_count * 4;
  jintArray arr = env->NewIntArray(static_cast<jsize>(total));
  if (arr == nullptr) {
    return nullptr;
  }
  jint* buf = env->GetIntArrayElements(arr, nullptr);
  if (buf == nullptr) {
    return nullptr;
  }
  jint* p = buf;
  *p++ = static_cast<jint>(res.start_line);
  *p++ = static_cast<jint>(res.total_line_count);
  *p++ = static_cast<jint>(res.exact_frontier_line);
  *p++ = static_cast<jint>(res.column_unit);
  *p++ = static_cast<jint>(res.status);
  *p++ = res.is_approximate ? 1 : 0;
  *p++ = static_cast<jint>(line_count);
  *p++ = static_cast<jint>(token_count);
  for (const LineEntry& le : res.lines) {
    *p++ = static_cast<jint>(le.token_offset);
    *p++ = static_cast<jint>(le.token_count);
    *p++ = static_cast<jint>(le.end_state);
    *p++ = static_cast<jint>(le.flags);
  }
  for (const Token& tok : res.tokens) {
    *p++ = static_cast<jint>(tok.start);
    *p++ = static_cast<jint>(tok.length);
    *p++ = static_cast<jint>(tok.style_id);
    *p++ = static_cast<jint>(tok.flags);
  }
  env->ReleaseIntArrayElements(arr, buf, 0);
  return arr;
}

/// Pack single-line analysis output into flat int[].
/// Layout: [endState, isTruncated, tokenCount, (start, length, styleId, flags)*tokenCount]
inline jintArray packLineAnalyzeResult(JNIEnv* env, const LineEntry& entry, const List<Token>& tokens) {
  const size_t token_count = tokens.size();
  const size_t total = 3 + token_count * 4;
  jintArray arr = env->NewIntArray(static_cast<jsize>(total));
  if (arr == nullptr) {
    return nullptr;
  }
  jint* buf = env->GetIntArrayElements(arr, nullptr);
  if (buf == nullptr) {
    return nullptr;
  }
  jint* p = buf;
  *p++ = static_cast<jint>(entry.end_state);
  *p++ = entry.isTruncated() ? 1 : 0;
  *p++ = static_cast<jint>(token_count);
  for (const Token& tok : tokens) {
    *p++ = static_cast<jint>(tok.start);
    *p++ = static_cast<jint>(tok.length);
    *p++ = static_cast<jint>(tok.style_id);
    *p++ = static_cast<jint>(tok.flags);
  }
  env->ReleaseIntArrayElements(arr, buf, 0);
  return arr;
}

/// Pack IndentGuideResult into flat int[] matching c_sweetline.h sl_int_buffer_t layout.
/// Layout: [guideCount, lineStateCount, startLine, totalLineCount,
///          (column, startLine, endLine, nestingLevel, scopeRuleId, continuesBefore, continuesAfter,
///           branchCount, (branchLine, branchCol)*branchCount)*guideCount,
///          (nestingLevel, scopeState, scopeColumn, indentLevel)*lineStateCount]
inline jintArray packIndentGuideResult(JNIEnv* env, const IndentGuideResult& res) {
  size_t total = 4;
  for (const IndentGuideLine& g : res.guide_lines) {
    total += 8 + g.branches.size() * 2;
  }
  total += res.line_states.size() * 4;

  jintArray arr = env->NewIntArray(static_cast<jsize>(total));
  if (arr == nullptr) {
    return nullptr;
  }
  jint* buf = env->GetIntArrayElements(arr, nullptr);
  if (buf == nullptr) {
    return nullptr;
  }
  jint* p = buf;
  *p++ = static_cast<jint>(res.guide_lines.size());
  *p++ = static_cast<jint>(res.line_states.size());
  *p++ = static_cast<jint>(res.start_line);
  *p++ = static_cast<jint>(res.total_line_count);
  for (const IndentGuideLine& g : res.guide_lines) {
    *p++ = g.column;
    *p++ = g.start_line;
    *p++ = g.end_line;
    *p++ = g.nesting_level;
    *p++ = g.scope_rule_id;
    *p++ = g.continues_before ? 1 : 0;
    *p++ = g.continues_after ? 1 : 0;
    *p++ = static_cast<jint>(g.branches.size());
    for (const IndentGuideLine::BranchPoint& bp : g.branches) {
      *p++ = bp.line;
      *p++ = bp.column;
    }
  }
  for (const LineScopeState& ls : res.line_states) {
    *p++ = ls.nesting_level;
    *p++ = static_cast<jint>(ls.scope_state);
    *p++ = ls.scope_column;
    *p++ = ls.indent_level;
  }
  env->ReleaseIntArrayElements(arr, buf, 0);
  return arr;
}

/// Pack BracketResult into flat int[] matching c_sweetline.h sl_int_buffer_t layout.
/// Layout: [startLine, totalLineCount, visibleLineCount, tokenStride(8),
///          (tokenCount, (startCol, endCol, depth, kind, state, partnerLine, partnerStartCol,
///           partnerEndCol)*tokenCount)*visibleLineCount]
inline jintArray packBracketResult(JNIEnv* env, const BracketResult& res) {
  constexpr jint kTokenStride = 8;
  size_t total = 4;
  for (const LineBrackets& lb : res.lines) {
    total += 1 + lb.tokens.size() * static_cast<size_t>(kTokenStride);
  }
  jintArray arr = env->NewIntArray(static_cast<jsize>(total));
  if (arr == nullptr) {
    return nullptr;
  }
  jint* buf = env->GetIntArrayElements(arr, nullptr);
  if (buf == nullptr) {
    return nullptr;
  }
  jint* p = buf;
  *p++ = static_cast<jint>(res.start_line);
  *p++ = static_cast<jint>(res.total_line_count);
  *p++ = static_cast<jint>(res.lines.size());
  *p++ = kTokenStride;
  for (const LineBrackets& lb : res.lines) {
    *p++ = static_cast<jint>(lb.tokens.size());
    for (const BracketToken& tok : lb.tokens) {
      *p++ = static_cast<jint>(tok.range.start.column);
      *p++ = static_cast<jint>(tok.range.end.column);
      *p++ = tok.depth;
      *p++ = static_cast<jint>(tok.kind);
      *p++ = static_cast<jint>(tok.state);
      *p++ = static_cast<jint>(tok.partner_range.start.line);
      *p++ = static_cast<jint>(tok.partner_range.start.column);
      *p++ = static_cast<jint>(tok.partner_range.end.column);
    }
  }
  env->ReleaseIntArrayElements(arr, buf, 0);
  return arr;
}

/// Pack EditResult into int[4]: [converged, dirtyStartLine, dirtyLineCount, exactFrontierLine].
inline jintArray packEditResult(JNIEnv* env, const EditResult& res) {
  jint values[4] = {
    res.converged ? 1 : 0,
    static_cast<jint>(res.dirty_start_line),
    static_cast<jint>(res.dirty_line_count),
    static_cast<jint>(res.exact_frontier_line)
  };
  jintArray arr = env->NewIntArray(4);
  if (arr != nullptr) {
    env->SetIntArrayRegion(arr, 0, 4, values);
  }
  return arr;
}

/// Pack AdvanceResult into int[6]:
/// [status, exactFrontierLine, processedLines, hasStateChange, changedStartLine, changedLineCount].
inline jintArray packAdvanceResult(JNIEnv* env, const AdvanceResult& res) {
  jint values[6] = {
    static_cast<jint>(res.status),
    static_cast<jint>(res.exact_frontier_line),
    static_cast<jint>(res.processed_lines),
    res.has_state_change ? 1 : 0,
    static_cast<jint>(res.changed_start_line),
    static_cast<jint>(res.changed_line_count)
  };
  jintArray arr = env->NewIntArray(6);
  if (arr != nullptr) {
    env->SetIntArrayRegion(arr, 0, 6, values);
  }
  return arr;
}

/// Pack matched bracket pair into int[6]:
/// [selfLine, selfCol, selfLen, partnerLine, partnerCol, partnerLen].
inline jintArray packBracketMatch(JNIEnv* env, const Range& self_range, const Range& partner_range) {
  const uint32_t self_len = self_range.end.column >= self_range.start.column
      ? (self_range.end.column - self_range.start.column) : 0U;
  const uint32_t partner_len = partner_range.end.column >= partner_range.start.column
      ? (partner_range.end.column - partner_range.start.column) : 0U;
  jint values[6] = {
    static_cast<jint>(self_range.start.line),
    static_cast<jint>(self_range.start.column),
    static_cast<jint>(self_len),
    static_cast<jint>(partner_range.start.line),
    static_cast<jint>(partner_range.start.column),
    static_cast<jint>(partner_len)
  };
  jintArray arr = env->NewIntArray(6);
  if (arr != nullptr) {
    env->SetIntArrayRegion(arr, 0, 6, values);
  }
  return arr;
}

/// Pack StylePalette into flat int[]: [hasInlineStyles, count, (foreground, background, flags)*count].
inline jintArray packStylePalette(JNIEnv* env, const StylePalette& pal) {
  const size_t count = pal.has_inline_styles ? pal.styles.size() : pal.names.size();
  const size_t total = 2 + count * 3;
  jintArray arr = env->NewIntArray(static_cast<jsize>(total));
  if (arr == nullptr) {
    return nullptr;
  }
  jint* buf = env->GetIntArrayElements(arr, nullptr);
  if (buf == nullptr) {
    return nullptr;
  }
  jint* p = buf;
  *p++ = pal.has_inline_styles ? 1 : 0;
  *p++ = static_cast<jint>(count);
  for (size_t i = 0; i < count; ++i) {
    if (pal.has_inline_styles && i < pal.styles.size()) {
      const Style& st = pal.styles[i];
      *p++ = st.foreground;
      *p++ = st.background;
      *p++ = static_cast<jint>(st.flags);
    } else {
      *p++ = 0;
      *p++ = 0;
      *p++ = 0;
    }
  }
  env->ReleaseIntArrayElements(arr, buf, 0);
  return arr;
}

/// Safely register native methods on an optional Java/Kotlin class, clearing ClassNotFoundException
/// when the class is absent (for example in KMP builds that omit helper classes).
inline void registerClassMethods(JNIEnv* env, const char* class_name,
                                 const JNINativeMethod* methods, jint count) {
  jclass java_class = env->FindClass(class_name);
  if (java_class == nullptr) {
    if (env->ExceptionCheck()) {
      env->ExceptionClear();
    }
    return;
  }
  if (env->RegisterNatives(java_class, methods, count) != JNI_OK) {
    if (env->ExceptionCheck()) {
      env->ExceptionClear();
    }
    for (jint i = 0; i < count; ++i) {
      if (env->RegisterNatives(java_class, &methods[i], 1) != JNI_OK) {
        if (env->ExceptionCheck()) {
          env->ExceptionClear();
        }
      }
    }
  }
  env->DeleteLocalRef(java_class);
}

/// JNI bindings for com.qiplat.sweetline.CancelToken.
class CancelTokenJni {
public:
  static jlong create(JNIEnv*, jclass) {
    return makeHandle<std::atomic<bool>>(false);
  }

  static void destroy(JNIEnv*, jclass, jlong handle) {
    deleteHandle<std::atomic<bool>>(handle);
  }

  static void cancel(JNIEnv*, jclass, jlong handle) {
    SharedPtr<std::atomic<bool>> flag = fromHandle<std::atomic<bool>>(handle);
    if (flag != nullptr) {
      flag->store(true, std::memory_order_release);
    }
  }

  static void reset(JNIEnv*, jclass, jlong handle) {
    SharedPtr<std::atomic<bool>> flag = fromHandle<std::atomic<bool>>(handle);
    if (flag != nullptr) {
      flag->store(false, std::memory_order_release);
    }
  }

  static jboolean isCancelled(JNIEnv*, jclass, jlong handle) {
    SharedPtr<std::atomic<bool>> flag = fromHandle<std::atomic<bool>>(handle);
    return (flag != nullptr && flag->load(std::memory_order_acquire)) ? JNI_TRUE : JNI_FALSE;
  }

  static constexpr const char* kJClassName = "com/qiplat/sweetline/CancelToken";
  static inline const JNINativeMethod kJMethods[] = {
    {"nativeCreate", "()J", reinterpret_cast<void*>(create)},
    {"nativeDestroy", "(J)V", reinterpret_cast<void*>(destroy)},
    {"nativeCancel", "(J)V", reinterpret_cast<void*>(cancel)},
    {"nativeReset", "(J)V", reinterpret_cast<void*>(reset)},
    {"nativeIsCancelled", "(J)Z", reinterpret_cast<void*>(isCancelled)},
  };

  static void registerMethods(JNIEnv* env) {
    registerClassMethods(env, kJClassName, kJMethods,
                         static_cast<jint>(sizeof(kJMethods) / sizeof(JNINativeMethod)));
  }
};

/// JNI bindings for com.qiplat.sweetline.Document.
class DocumentJni {
public:
  static jlong create(JNIEnv* env, jclass, jstring uri, jstring content) {
    U8String uri_str = jstringToUtf8(env, uri);
    U8String content_str = jstringToUtf8(env, content);
    return makeHandle<Document>(std::move(uri_str), content_str);
  }

  static void destroy(JNIEnv*, jclass, jlong handle) {
    deleteHandle<Document>(handle);
  }

  static jstring getUri(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    if (doc == nullptr) {
      return utf8ToJstring(env, {});
    }
    return utf8ToJstring(env, doc->uri());
  }

  static jint lineCount(JNIEnv*, jclass, jlong handle) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    return doc != nullptr ? static_cast<jint>(doc->lineCount()) : 0;
  }

  static void setText(JNIEnv* env, jclass, jlong handle, jstring text) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    if (doc == nullptr) {
      return;
    }
    U8String content = jstringToUtf8(env, text);
    doc->setText(content);
  }

  static jstring getText(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    if (doc == nullptr) {
      return utf8ToJstring(env, {});
    }
    return utf8ToJstring(env, doc->getText());
  }

  static jstring lineText(JNIEnv* env, jclass, jlong handle, jint line) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    if (doc == nullptr || line < 0) {
      return utf8ToJstring(env, {});
    }
    return utf8ToJstring(env, doc->lineText(static_cast<uint32_t>(line)));
  }

  static jintArray patch(JNIEnv* env, jclass, jlong handle, jint start_line, jint start_col,
                         jint end_line, jint end_col, jstring new_text, jint column_unit) {
    SharedPtr<Document> doc = fromHandle<Document>(handle);
    if (doc == nullptr) {
      return nullptr;
    }
    Range range {{clampU32(start_line), clampU32(start_col)}, {clampU32(end_line), clampU32(end_col)}};
    U8String text_str = jstringToUtf8(env, new_text);
    LineEdit edit = doc->patch(range, text_str, toColumnUnit(column_unit));
    jint values[3] = {
      static_cast<jint>(edit.start_line),
      static_cast<jint>(edit.old_end_line),
      static_cast<jint>(edit.new_end_line)
    };
    jintArray arr = env->NewIntArray(3);
    if (arr != nullptr) {
      env->SetIntArrayRegion(arr, 0, 3, values);
    }
    return arr;
  }

  static constexpr const char* kJClassName = "com/qiplat/sweetline/Document";
  static inline const JNINativeMethod kJMethods[] = {
    {"nativeCreate", "(Ljava/lang/String;Ljava/lang/String;)J", reinterpret_cast<void*>(create)},
    {"nativeDestroy", "(J)V", reinterpret_cast<void*>(destroy)},
    {"nativeGetUri", "(J)Ljava/lang/String;", reinterpret_cast<void*>(getUri)},
    {"nativeLineCount", "(J)I", reinterpret_cast<void*>(lineCount)},
    {"nativeSetText", "(JLjava/lang/String;)V", reinterpret_cast<void*>(setText)},
    {"nativeGetText", "(J)Ljava/lang/String;", reinterpret_cast<void*>(getText)},
    {"nativeLineText", "(JI)Ljava/lang/String;", reinterpret_cast<void*>(lineText)},
    {"nativePatch", "(JIIIILjava/lang/String;I)[I", reinterpret_cast<void*>(patch)},
  };

  static void registerMethods(JNIEnv* env) {
    registerClassMethods(env, kJClassName, kJMethods,
                         static_cast<jint>(sizeof(kJMethods) / sizeof(JNINativeMethod)));
  }
};

/// JNI bindings for com.qiplat.sweetline.Engine.
class EngineJni {
public:
  static SharedPtr<const Syntax> resolveSyntax(const SharedPtr<Engine>& engine, const U8String& syntax_or_file) {
    if (engine == nullptr || syntax_or_file.empty()) {
      return nullptr;
    }
    SharedPtr<const Syntax> syn = engine->findSyntaxByName(syntax_or_file);
    if (syn == nullptr) {
      syn = engine->findSyntaxByFileName(syntax_or_file);
    }
    return syn;
  }

  static jlong create(JNIEnv*, jclass) {
    return makeHandle<Engine>();
  }

  static void destroy(JNIEnv*, jclass, jlong handle) {
    deleteHandle<Engine>(handle);
  }

  static void defineMacro(JNIEnv* env, jclass, jlong handle, jstring name) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || name == nullptr) {
      return;
    }
    engine->defineMacro(jstringToUtf8(env, name));
  }

  static void undefineMacro(JNIEnv* env, jclass, jlong handle, jstring name) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || name == nullptr) {
      return;
    }
    engine->undefineMacro(jstringToUtf8(env, name));
  }

  static jboolean isMacroDefined(JNIEnv* env, jclass, jlong handle, jstring name) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || name == nullptr) {
      return JNI_FALSE;
    }
    return engine->isMacroDefined(jstringToUtf8(env, name)) ? JNI_TRUE : JNI_FALSE;
  }

  static void registerStyle(JNIEnv* env, jclass, jlong handle, jstring name, jint style_id) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || name == nullptr) {
      return;
    }
    engine->registerStyle(jstringToUtf8(env, name), style_id);
  }

  static jstring styleName(JNIEnv* env, jclass, jlong handle, jint style_id) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr) {
      return utf8ToJstring(env, "default");
    }
    return utf8ToJstring(env, engine->styleName(style_id));
  }

  static jstring compileJson(JNIEnv* env, jclass, jlong handle, jstring json, jboolean inline_style) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || json == nullptr) {
      return nullptr;
    }
    U8String json_str = jstringToUtf8(env, json);
    try {
      SharedPtr<const Syntax> syntax = engine->compileJson(json_str, inline_style == JNI_TRUE);
      return syntax != nullptr ? utf8ToJstring(env, syntax->name()) : nullptr;
    } catch (const SyntaxCompileError& error) {
      throwSyntaxCompileError(env, error);
      return nullptr;
    }
  }

  static jstring compileFile(JNIEnv* env, jclass, jlong handle, jstring path, jboolean inline_style) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || path == nullptr) {
      return nullptr;
    }
    U8String path_str = jstringToUtf8(env, path);
    try {
      SharedPtr<const Syntax> syntax = engine->compileFile(path_str, inline_style == JNI_TRUE);
      return syntax != nullptr ? utf8ToJstring(env, syntax->name()) : nullptr;
    } catch (const SyntaxCompileError& error) {
      throwSyntaxCompileError(env, error);
      return nullptr;
    }
  }

  static jintArray getPalette(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    SharedPtr<const Syntax> syntax = resolveSyntax(engine, jstringToUtf8(env, syntax_or_file));
    if (syntax == nullptr) {
      return nullptr;
    }
    return packStylePalette(env, syntax->palette());
  }

  static jobjectArray getPaletteNames(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    SharedPtr<const Syntax> syntax = resolveSyntax(engine, jstringToUtf8(env, syntax_or_file));
    if (syntax == nullptr) {
      return nullptr;
    }
    return makeStringArray(env, syntax->palette().names);
  }

  static jintArray highlightText(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file, jstring text,
                                 jint column_unit, jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                 jint approximate_lookback, jboolean enable_indent_guides,
                                 jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    U8String route = jstringToUtf8(env, syntax_or_file);
    U8String content = jstringToUtf8(env, text);
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    HighlightResult res = engine->highlightText(route, content, toColumnUnit(column_unit), cfg);
    return packHighlightResult(env, res);
  }

  static jintArray analyzeLine(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file, jstring line_text,
                               jint start_state, jint column_unit, jint tab_size, jint max_line_bytes,
                               jlong regex_retry_limit, jint approximate_lookback,
                               jboolean enable_indent_guides, jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    U8String route = jstringToUtf8(env, syntax_or_file);
    U8String line_str = jstringToUtf8(env, line_text);
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    List<Token> tokens;
    LineEntry entry = engine->analyzeLine(route, line_str, clampU32(start_state), tokens,
                                          toColumnUnit(column_unit), cfg);
    return packLineAnalyzeResult(env, entry, tokens);
  }

  static jintArray analyzeIndentGuides(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file, jstring text,
                                       jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                       jint approximate_lookback, jboolean enable_indent_guides,
                                       jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    U8String route = jstringToUtf8(env, syntax_or_file);
    U8String content = jstringToUtf8(env, text);
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    IndentGuideResult res = engine->analyzeIndentGuides(route, content, cfg);
    return packIndentGuideResult(env, res);
  }

  static jintArray analyzeBracketPairs(JNIEnv* env, jclass, jlong handle, jstring syntax_or_file, jstring text,
                                       jint column_unit, jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                       jint approximate_lookback, jboolean enable_indent_guides,
                                       jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_or_file == nullptr) {
      return nullptr;
    }
    U8String route = jstringToUtf8(env, syntax_or_file);
    U8String content = jstringToUtf8(env, text);
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    BracketResult res = engine->analyzeBracketPairs(route, content, toColumnUnit(column_unit), cfg);
    return packBracketResult(env, res);
  }

  static jlong createAnalyzerByFileName(JNIEnv* env, jclass, jlong handle, jstring file_name, jobject source,
                                        jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                        jint approximate_lookback, jboolean enable_indent_guides,
                                        jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || file_name == nullptr || source == nullptr) {
      return 0;
    }
    auto jni_source = makeSharedPtr<JniLineSource>(env, source);
    if (!jni_source->isValid()) {
      return 0;
    }
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    UniquePtr<Analyzer> analyzer = engine->createAnalyzerByFileName(jstringToUtf8(env, file_name),
                                                                    std::move(jni_source), cfg);
    return toHandle(SharedPtr<Analyzer>(std::move(analyzer)));
  }

  static jlong createAnalyzerBySyntax(JNIEnv* env, jclass, jlong handle, jstring syntax_name, jobject source,
                                      jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                      jint approximate_lookback, jboolean enable_indent_guides,
                                      jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    if (engine == nullptr || syntax_name == nullptr || source == nullptr) {
      return 0;
    }
    auto jni_source = makeSharedPtr<JniLineSource>(env, source);
    if (!jni_source->isValid()) {
      return 0;
    }
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    UniquePtr<Analyzer> analyzer = engine->createAnalyzerByName(jstringToUtf8(env, syntax_name),
                                                                std::move(jni_source), cfg);
    return toHandle(SharedPtr<Analyzer>(std::move(analyzer)));
  }

  static jlong createDocumentAnalyzer(JNIEnv* env, jclass, jlong handle, jlong doc_handle, jstring syntax_or_file,
                                      jint tab_size, jint max_line_bytes, jlong regex_retry_limit,
                                      jint approximate_lookback, jboolean enable_indent_guides,
                                      jboolean enable_bracket_pairs) {
    SharedPtr<Engine> engine = fromHandle<Engine>(handle);
    SharedPtr<Document> doc = fromHandle<Document>(doc_handle);
    if (engine == nullptr || doc == nullptr) {
      return 0;
    }
    AnalyzerConfig cfg = makeAnalyzerConfig(tab_size, max_line_bytes, regex_retry_limit,
                                            approximate_lookback, enable_indent_guides, enable_bracket_pairs);
    U8String route = jstringToUtf8(env, syntax_or_file);
    if (route.empty()) {
      UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(std::move(doc), cfg);
      return toHandle(SharedPtr<DocumentAnalyzer>(std::move(analyzer)));
    }
    SharedPtr<const Syntax> syn = resolveSyntax(engine, route);
    if (syn == nullptr) {
      return 0;
    }
    return toHandle(makeSharedPtr<DocumentAnalyzer>(std::move(syn), std::move(doc), cfg));
  }

  static constexpr const char* kJClassName = "com/qiplat/sweetline/Engine";
  static inline const JNINativeMethod kJMethods[] = {
    {"nativeCreate", "()J", reinterpret_cast<void*>(create)},
    {"nativeDestroy", "(J)V", reinterpret_cast<void*>(destroy)},
    {"nativeDefineMacro", "(JLjava/lang/String;)V", reinterpret_cast<void*>(defineMacro)},
    {"nativeUndefineMacro", "(JLjava/lang/String;)V", reinterpret_cast<void*>(undefineMacro)},
    {"nativeIsMacroDefined", "(JLjava/lang/String;)Z", reinterpret_cast<void*>(isMacroDefined)},
    {"nativeRegisterStyle", "(JLjava/lang/String;I)V", reinterpret_cast<void*>(registerStyle)},
    {"nativeStyleName", "(JI)Ljava/lang/String;", reinterpret_cast<void*>(styleName)},
    {"nativeCompileJson", "(JLjava/lang/String;Z)Ljava/lang/String;", reinterpret_cast<void*>(compileJson)},
    {"nativeCompileFile", "(JLjava/lang/String;Z)Ljava/lang/String;", reinterpret_cast<void*>(compileFile)},
    {"nativeGetPalette", "(JLjava/lang/String;)[I", reinterpret_cast<void*>(getPalette)},
    {"nativeGetPaletteNames", "(JLjava/lang/String;)[Ljava/lang/String;", reinterpret_cast<void*>(getPaletteNames)},
    {"nativeHighlightText", "(JLjava/lang/String;Ljava/lang/String;IIIJIZZ)[I",
     reinterpret_cast<void*>(highlightText)},
    {"nativeAnalyzeLine", "(JLjava/lang/String;Ljava/lang/String;IIIIJIZZ)[I",
     reinterpret_cast<void*>(analyzeLine)},
    {"nativeAnalyzeIndentGuides", "(JLjava/lang/String;Ljava/lang/String;IIJIZZ)[I",
     reinterpret_cast<void*>(analyzeIndentGuides)},
    {"nativeAnalyzeBracketPairs", "(JLjava/lang/String;Ljava/lang/String;IIIJIZZ)[I",
     reinterpret_cast<void*>(analyzeBracketPairs)},
    {"nativeCreateAnalyzerByFileName", "(JLjava/lang/String;Lcom/qiplat/sweetline/LineSource;IIJIZZ)J",
     reinterpret_cast<void*>(createAnalyzerByFileName)},
    {"nativeCreateAnalyzerBySyntax", "(JLjava/lang/String;Lcom/qiplat/sweetline/LineSource;IIJIZZ)J",
     reinterpret_cast<void*>(createAnalyzerBySyntax)},
    {"nativeCreateDocumentAnalyzer", "(JJLjava/lang/String;IIJIZZ)J",
     reinterpret_cast<void*>(createDocumentAnalyzer)},
  };

  static void registerMethods(JNIEnv* env) {
    registerClassMethods(env, kJClassName, kJMethods,
                         static_cast<jint>(sizeof(kJMethods) / sizeof(JNINativeMethod)));
  }
};

/// JNI bindings for com.qiplat.sweetline.Analyzer.
class AnalyzerJni {
public:
  static void destroy(JNIEnv*, jclass, jlong handle) {
    deleteHandle<Analyzer>(handle);
  }

  static jintArray applyEdits(JNIEnv* env, jclass, jlong handle, jintArray edits_arr,
                              jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    List<LineEdit> edits;
    if (edits_arr != nullptr) {
      const jsize len = env->GetArrayLength(edits_arr);
      const size_t count = static_cast<size_t>(len >= 0 ? len / 3 : 0);
      if (count > 0) {
        jint* raw = env->GetIntArrayElements(edits_arr, nullptr);
        if (raw != nullptr) {
          edits.reserve(count);
          for (size_t i = 0; i < count; ++i) {
            edits.push_back({clampU32(raw[i * 3]), clampU32(raw[i * 3 + 1]), clampU32(raw[i * 3 + 2])});
          }
          env->ReleaseIntArrayElements(edits_arr, raw, JNI_ABORT);
        }
      }
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    EditResult res = analyzer->applyEdits(edits.data(), edits.size(), pinned.budget);
    return packEditResult(env, res);
  }

  static jintArray advanceHighlight(JNIEnv* env, jclass, jlong handle, jint target_line,
                                    jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    AdvanceResult res = analyzer->advanceHighlight(clampU32(target_line), pinned.budget);
    return packAdvanceResult(env, res);
  }

  static jintArray advanceStructure(JNIEnv* env, jclass, jlong handle, jint target_line,
                                    jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    AdvanceResult res = analyzer->advanceStructure(clampU32(target_line), pinned.budget);
    return packAdvanceResult(env, res);
  }

  static jintArray queryHighlight(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count,
                                  jint column_unit, jint mode, jint max_lines, jint max_bytes,
                                  jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    HighlightQueryOptions opts;
    opts.column_unit = toColumnUnit(column_unit);
    opts.mode = toHighlightMode(mode);
    opts.budget = pinned.budget;
    HighlightResult res;
    analyzer->queryHighlight(clampU32(start_line), clampU32(line_count), res, opts);
    return packHighlightResult(env, res);
  }

  static jintArray queryIndentGuides(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count,
                                     jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    IndentGuideResult res;
    analyzer->queryIndentGuides(clampU32(start_line), clampU32(line_count), res, pinned.budget);
    return packIndentGuideResult(env, res);
  }

  static jintArray queryBracketPairs(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count,
                                     jint column_unit, jint max_lines, jint max_bytes,
                                     jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    BracketResult res;
    analyzer->queryBracketPairs(clampU32(start_line), clampU32(line_count), res,
                                toColumnUnit(column_unit), pinned.budget);
    return packBracketResult(env, res);
  }

  static jintArray findMatchingBracket(JNIEnv* env, jclass, jlong handle, jint line, jint col, jint column_unit,
                                       jint max_lines, jint max_bytes, jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr || line < 0 || col < 0) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    Range self_range;
    Range partner_range;
    if (!analyzer->findMatchingBracket(static_cast<uint32_t>(line), static_cast<uint32_t>(col),
                                       self_range, partner_range, toColumnUnit(column_unit), pinned.budget)) {
      return nullptr;
    }
    return packBracketMatch(env, self_range, partner_range);
  }

  static jint highlightFrontier(JNIEnv*, jclass, jlong handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    return analyzer != nullptr ? static_cast<jint>(analyzer->highlightFrontier()) : 0;
  }

  static jint structureFrontier(JNIEnv*, jclass, jlong handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    return analyzer != nullptr ? static_cast<jint>(analyzer->structureFrontier()) : 0;
  }

  static jintArray getPalette(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr || analyzer->syntax() == nullptr) {
      return nullptr;
    }
    return packStylePalette(env, analyzer->syntax()->palette());
  }

  static jobjectArray getPaletteNames(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<Analyzer> analyzer = fromHandle<Analyzer>(handle);
    if (analyzer == nullptr || analyzer->syntax() == nullptr) {
      return nullptr;
    }
    return makeStringArray(env, analyzer->syntax()->palette().names);
  }

  static constexpr const char* kJClassName = "com/qiplat/sweetline/Analyzer";
  static inline const JNINativeMethod kJMethods[] = {
    {"nativeDestroy", "(J)V", reinterpret_cast<void*>(destroy)},
    {"nativeApplyEdits", "(J[IIIJJ)[I", reinterpret_cast<void*>(applyEdits)},
    {"nativeAdvanceHighlight", "(JIIIJJ)[I", reinterpret_cast<void*>(advanceHighlight)},
    {"nativeAdvanceStructure", "(JIIIJJ)[I", reinterpret_cast<void*>(advanceStructure)},
    {"nativeQueryHighlight", "(JIIIIIIJJ)[I", reinterpret_cast<void*>(queryHighlight)},
    {"nativeQueryIndentGuides", "(JIIIIJJ)[I", reinterpret_cast<void*>(queryIndentGuides)},
    {"nativeQueryBracketPairs", "(JIIIIIJJ)[I", reinterpret_cast<void*>(queryBracketPairs)},
    {"nativeFindMatchingBracket", "(JIIIIIJJ)[I", reinterpret_cast<void*>(findMatchingBracket)},
    {"nativeHighlightFrontier", "(J)I", reinterpret_cast<void*>(highlightFrontier)},
    {"nativeStructureFrontier", "(J)I", reinterpret_cast<void*>(structureFrontier)},
    {"nativeGetPalette", "(J)[I", reinterpret_cast<void*>(getPalette)},
    {"nativeGetPaletteNames", "(J)[Ljava/lang/String;", reinterpret_cast<void*>(getPaletteNames)},
  };

  static void registerMethods(JNIEnv* env) {
    registerClassMethods(env, kJClassName, kJMethods,
                         static_cast<jint>(sizeof(kJMethods) / sizeof(JNINativeMethod)));
  }
};

/// JNI bindings for com.qiplat.sweetline.DocumentAnalyzer.
class DocumentAnalyzerJni {
public:
  static void destroy(JNIEnv*, jclass, jlong handle) {
    deleteHandle<DocumentAnalyzer>(handle);
  }

  static jintArray analyze(JNIEnv* env, jclass, jlong handle, jint column_unit) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    HighlightResult res = analyzer->analyze(toColumnUnit(column_unit));
    return packHighlightResult(env, res);
  }

  static jintArray analyzeRange(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count,
                                jint column_unit, jint mode) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    LineRange range {clampU32(start_line), clampU32(line_count)};
    HighlightResult res = analyzer->analyzeRange(range, toColumnUnit(column_unit), toHighlightMode(mode));
    return packHighlightResult(env, res);
  }

  static jintArray patchAndAnalyze(JNIEnv* env, jclass, jlong handle, jint start_line, jint start_col,
                                   jint end_line, jint end_col, jstring new_text, jint column_unit) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    Range range {{clampU32(start_line), clampU32(start_col)}, {clampU32(end_line), clampU32(end_col)}};
    U8String text_str = jstringToUtf8(env, new_text);
    HighlightResult res = analyzer->patchAndAnalyze(range, text_str, toColumnUnit(column_unit));
    return packHighlightResult(env, res);
  }

  static jintArray patchAndAnalyzeRange(JNIEnv* env, jclass, jlong handle, jint start_line, jint start_col,
                                        jint end_line, jint end_col, jstring new_text,
                                        jint visible_start_line, jint visible_line_count, jint column_unit) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    Range range {{clampU32(start_line), clampU32(start_col)}, {clampU32(end_line), clampU32(end_col)}};
    U8String text_str = jstringToUtf8(env, new_text);
    LineRange visible {clampU32(visible_start_line), clampU32(visible_line_count)};
    HighlightResult res = analyzer->patchAndAnalyzeRange(range, text_str, visible, toColumnUnit(column_unit));
    return packHighlightResult(env, res);
  }

  static jintArray analyzeIndentGuides(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    IndentGuideResult res = analyzer->analyzeIndentGuides();
    return packIndentGuideResult(env, res);
  }

  static jintArray analyzeIndentGuidesRange(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    LineRange range {clampU32(start_line), clampU32(line_count)};
    IndentGuideResult res = analyzer->analyzeIndentGuides(range);
    return packIndentGuideResult(env, res);
  }

  static jintArray analyzeBracketPairs(JNIEnv* env, jclass, jlong handle, jint column_unit) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    BracketResult res = analyzer->analyzeBracketPairs(toColumnUnit(column_unit));
    return packBracketResult(env, res);
  }

  static jintArray analyzeBracketPairsRange(JNIEnv* env, jclass, jlong handle, jint start_line, jint line_count,
                                            jint column_unit, jint max_lines, jint max_bytes,
                                            jlong max_microseconds, jlong cancel_handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return nullptr;
    }
    PinnedBudget pinned(max_lines, max_bytes, max_microseconds, cancel_handle);
    LineRange range {clampU32(start_line), clampU32(line_count)};
    BracketResult res = analyzer->analyzeBracketPairs(range, toColumnUnit(column_unit), pinned.budget);
    return packBracketResult(env, res);
  }

  static jintArray findMatchingBracket(JNIEnv* env, jclass, jlong handle, jint line, jint col, jint column_unit) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr || line < 0 || col < 0) {
      return nullptr;
    }
    Range self_range;
    Range partner_range;
    if (!analyzer->findMatchingBracket(static_cast<uint32_t>(line), static_cast<uint32_t>(col),
                                       self_range, partner_range, toColumnUnit(column_unit))) {
      return nullptr;
    }
    return packBracketMatch(env, self_range, partner_range);
  }

  static jlong getDocument(JNIEnv*, jclass, jlong handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return 0;
    }
    return toHandle(analyzer->documentPtr());
  }

  static jlong getCoreAnalyzer(JNIEnv*, jclass, jlong handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr) {
      return 0;
    }
    SharedPtr<Analyzer> aliased(analyzer, &analyzer->core());
    return toHandle(std::move(aliased));
  }

  static jintArray getPalette(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr || analyzer->syntax() == nullptr) {
      return nullptr;
    }
    return packStylePalette(env, analyzer->syntax()->palette());
  }

  static jobjectArray getPaletteNames(JNIEnv* env, jclass, jlong handle) {
    SharedPtr<DocumentAnalyzer> analyzer = fromHandle<DocumentAnalyzer>(handle);
    if (analyzer == nullptr || analyzer->syntax() == nullptr) {
      return nullptr;
    }
    return makeStringArray(env, analyzer->syntax()->palette().names);
  }

  static constexpr const char* kJClassName = "com/qiplat/sweetline/DocumentAnalyzer";
  static inline const JNINativeMethod kJMethods[] = {
    {"nativeDestroy", "(J)V", reinterpret_cast<void*>(destroy)},
    {"nativeAnalyze", "(JI)[I", reinterpret_cast<void*>(analyze)},
    {"nativeAnalyzeRange", "(JIIII)[I", reinterpret_cast<void*>(analyzeRange)},
    {"nativePatchAndAnalyze", "(JIIIILjava/lang/String;I)[I", reinterpret_cast<void*>(patchAndAnalyze)},
    {"nativePatchAndAnalyzeRange", "(JIIIILjava/lang/String;III)[I", reinterpret_cast<void*>(patchAndAnalyzeRange)},
    {"nativeAnalyzeIndentGuides", "(J)[I", reinterpret_cast<void*>(analyzeIndentGuides)},
    {"nativeAnalyzeIndentGuidesRange", "(JII)[I", reinterpret_cast<void*>(analyzeIndentGuidesRange)},
    {"nativeAnalyzeBracketPairs", "(JI)[I", reinterpret_cast<void*>(analyzeBracketPairs)},
    {"nativeAnalyzeBracketPairsRange", "(JIIIIIJJ)[I", reinterpret_cast<void*>(analyzeBracketPairsRange)},
    {"nativeFindMatchingBracket", "(JIII)[I", reinterpret_cast<void*>(findMatchingBracket)},
    {"nativeGetDocument", "(J)J", reinterpret_cast<void*>(getDocument)},
    {"nativeGetCoreAnalyzer", "(J)J", reinterpret_cast<void*>(getCoreAnalyzer)},
    {"nativeGetPalette", "(J)[I", reinterpret_cast<void*>(getPalette)},
    {"nativeGetPaletteNames", "(J)[Ljava/lang/String;", reinterpret_cast<void*>(getPaletteNames)},
  };

  static void registerMethods(JNIEnv* env) {
    registerClassMethods(env, kJClassName, kJMethods,
                         static_cast<jint>(sizeof(kJMethods) / sizeof(JNINativeMethod)));
  }
};

} // namespace sweetline_jni

#endif // SWEETLINE_JENGINE_HPP
