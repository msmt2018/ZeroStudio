#include <filesystem>
#include <cstdio>
#include <cstring>
#include <iterator>
#include <stdexcept>
#include <vector>
#include <utf8.h>
#ifdef _WIN32
#include <windows.h>
#elif !defined(ANDROID) && !defined(__ANDROID__)
#include <iconv.h>
#endif
#include <fstream>
#include <oniguruma.h>
#include "sweetline/util.h"

#ifdef _WIN32
std::string windowsGBKToUTF8(const std::string& gbk_str) {
  if (gbk_str.empty()) {
    return "";
  }
  // GBK to Unicode
  int unicode_len = MultiByteToWideChar(CP_ACP, 0,
    gbk_str.c_str(), -1, NULL, 0);
  wchar_t* unicode_str = new wchar_t[unicode_len];
  MultiByteToWideChar(CP_ACP, 0,
    gbk_str.c_str(), -1, unicode_str, unicode_len);
  // Unicode to UTF-8
  int utf8_len = WideCharToMultiByte(CP_UTF8, 0,
    unicode_str, -1, NULL, 0, NULL, NULL);
  char* utf8_str = new char[utf8_len];
  WideCharToMultiByte(CP_UTF8, 0,
    unicode_str, -1, utf8_str, utf8_len, NULL, NULL);
  std::string result(utf8_str);
  delete[] unicode_str;
  delete[] utf8_str;
  return result;
}

std::string windowsUTF8ToGBK(const std::string& utf8_str) {
  if (utf8_str.empty()) {
    return "";
  }
  // UTF-8 to Unicode (UTF-16)
  int wlen = MultiByteToWideChar(CP_UTF8, 0, utf8_str.c_str(), -1, nullptr, 0);
  if (wlen == 0) return "";
  std::vector<wchar_t> wbuf(wlen);
  MultiByteToWideChar(CP_UTF8, 0, utf8_str.c_str(), -1, wbuf.data(), wlen);
  // Unicode (UTF-16) to GBK
  int gbk_len = WideCharToMultiByte(CP_ACP, 0, wbuf.data(), -1, nullptr, 0, nullptr, nullptr);
  if (gbk_len == 0) return "";
  std::vector<char> gbk_buf(gbk_len);
  WideCharToMultiByte(CP_ACP, 0, wbuf.data(), -1, gbk_buf.data(), gbk_len, nullptr, nullptr);
  return std::string(gbk_buf.data());
}
#elif !defined(ANDROID) && !defined(__ANDROID__)
std::string convertEncoding(const std::string& input,
                           const std::string& in_encoding,
                           const std::string& out_encoding) {
  iconv_t cd = iconv_open(out_encoding.c_str(), in_encoding.c_str());
  if (cd == (iconv_t)-1) {
    throw std::runtime_error("iconv_open failed");
  }

  size_t in_bytes = input.size();
  size_t out_bytes = in_bytes * 4; // Reserve enough space
  std::string output(out_bytes, '\0');

  char* in_ptr = const_cast<char*>(input.data());
  char* out_ptr = const_cast<char*>(output.data());

  if (iconv(cd, &in_ptr, &in_bytes, &out_ptr, &out_bytes) == (size_t)-1) {
    iconv_close(cd);
    throw std::runtime_error("iconv conversion failed");
  }

  iconv_close(cd);
  output.resize(output.size() - out_bytes); // Resize to actual size
  return output;
}
#endif

namespace NS_SWEETLINE {
  bool Utf8Util::isPureAscii(std::string_view str) {
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    size_t len = str.size();
    size_t i = 0;
    constexpr uint64_t kHighBits = 0x8080808080808080ULL;
    while (i + 8 <= len) {
      uint64_t word = 0;
      std::memcpy(&word, p + i, sizeof(word));
      if ((word & kHighBits) != 0) {
        return false;
      }
      i += 8;
    }
    while (i < len) {
      if ((p[i] & 0x80U) != 0) {
        return false;
      }
      ++i;
    }
    return true;
  }

  size_t Utf8Util::countCharsFast(std::string_view str) {
    if (isPureAscii(str)) {
      return str.size();
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    size_t count = 0;
    for (size_t i = 0; i < str.size(); ++i) {
      if ((p[i] & 0xC0U) != 0x80U) {
        ++count;
      }
    }
    return count;
  }

  size_t Utf8Util::countUtf16UnitsFast(std::string_view str) {
    if (isPureAscii(str)) {
      return str.size();
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    size_t units = 0;
    for (size_t i = 0; i < str.size(); ++i) {
      unsigned char b = p[i];
      if ((b & 0xC0U) != 0x80U) {
        units += 1;
        if ((b & 0xF8U) == 0xF0U) {
          units += 1; // 4-byte UTF-8 => UTF-16 surrogate pair (2 code units)
        }
      }
    }
    return units;
  }

  size_t Utf8Util::advanceCodepoints(std::string_view str, size_t& byte_pos, size_t& col_pos, size_t target_byte) {
    if (target_byte > str.size()) {
      target_byte = str.size();
    }
    if (target_byte < byte_pos) {
      byte_pos = 0;
      col_pos = 0;
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    while (byte_pos < target_byte) {
      if ((p[byte_pos] & 0xC0U) != 0x80U) {
        ++col_pos;
      }
      ++byte_pos;
    }
    return col_pos;
  }

  size_t Utf8Util::advanceUtf16Units(std::string_view str, size_t& byte_pos, size_t& col_pos, size_t target_byte) {
    if (target_byte > str.size()) {
      target_byte = str.size();
    }
    if (target_byte < byte_pos) {
      byte_pos = 0;
      col_pos = 0;
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    while (byte_pos < target_byte) {
      unsigned char b = p[byte_pos];
      if ((b & 0xC0U) != 0x80U) {
        col_pos += 1;
        if ((b & 0xF8U) == 0xF0U) {
          col_pos += 1;
        }
      }
      ++byte_pos;
    }
    return col_pos;
  }

  size_t Utf8Util::alignToUtf8Boundary(std::string_view str, size_t byte_limit) {
    if (byte_limit >= str.size()) {
      return str.size();
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(str.data());
    while (byte_limit > 0 && (p[byte_limit] & 0xC0U) == 0x80U) {
      --byte_limit;
    }
    return byte_limit;
  }

  size_t Utf8Util::countChars(const U8String& str) {
    return countCharsFast(str);
  }
  
  size_t Utf8Util::charPosToBytePos(const U8String& str, size_t char_pos) {
    if (char_pos == 0) return 0;
    if (isPureAscii(str)) {
      return char_pos < str.size() ? char_pos : str.size();
    }

    auto it = str.begin();
    for (size_t i = 0; i < char_pos && it != str.end(); ++i) {
      utf8::next(it, str.end());
    }
    return it - str.begin();
  }
  
  size_t Utf8Util::bytePosToCharPos(const U8String& str, size_t byte_pos) {
    if (byte_pos == 0) return 0;
    if (byte_pos > str.size()) {
      byte_pos = str.size();
    }
    return countCharsFast(std::string_view(str.data(), byte_pos));
  }
  
  U8String Utf8Util::utf8Substr(const U8String& str, size_t start_char, size_t char_count) {
    if (isPureAscii(str)) {
      if (start_char >= str.size()) {
        return {};
      }
      return str.substr(start_char, char_count);
    }
    auto start_it = str.begin();
    auto end_it = str.begin();

    // Move to start character
    for (size_t i = 0; i < start_char && start_it != str.end(); ++i) {
      utf8::next(start_it, str.end());
    }

    // Move to end character
    end_it = start_it;
    for (size_t i = 0; i < char_count && end_it != str.end(); ++i) {
      utf8::next(end_it, str.end());
    }

    return {start_it, end_it};
  }
  
  bool Utf8Util::isValidUTF8(const U8String& str) {
    return utf8::is_valid(str.begin(), str.end());
  }

  std::wstring StrUtil::toWString(const std::string& s) {
#ifdef _WIN32
    if (s.empty()) {
      return {};
    }
    int size_needed = MultiByteToWideChar(CP_UTF8, 0, &s[0],
      static_cast<int>(s.size()),nullptr, 0);
    std::wstring wstr(size_needed, 0);
    MultiByteToWideChar(CP_UTF8, 0, &s[0],
      static_cast<int>(s.size()), &wstr[0], size_needed);
    return wstr;
#else
    if (s.empty()) {
      return {};
    }
    std::wstring result;
    result.reserve(s.size());
    if constexpr (sizeof(wchar_t) == 2) {
      utf8::utf8to16(s.begin(), s.end(), std::back_inserter(result));
    } else {
      utf8::utf8to32(s.begin(), s.end(), std::back_inserter(result));
    }
    return result;
#endif
  }

  std::string StrUtil::toString(const std::wstring& ws) {
#ifdef _WIN32
    if (ws.empty()) {
      return {};
    }
    int size_needed = WideCharToMultiByte(CP_UTF8, 0, &ws[0],
      static_cast<int>(ws.size()), nullptr, 0, nullptr, nullptr);
    std::string str(size_needed, 0);
    WideCharToMultiByte(CP_UTF8, 0, &ws[0],
      static_cast<int>(ws.size()), str.data(), size_needed, nullptr, nullptr);
    return str;
#else
    if (ws.empty()) {
      return {};
    }
    std::string result;
    result.reserve(ws.size());
    if constexpr (sizeof(wchar_t) == 2) {
      utf8::utf16to8(ws.begin(), ws.end(), std::back_inserter(result));
    } else {
      utf8::utf32to8(ws.begin(), ws.end(), std::back_inserter(result));
    }
    return result;
#endif
  }

  UniquePtr<const char[]> StrUtil::toCString(const std::wstring& ws) {
#ifdef _WIN32
    const int size_needed = WideCharToMultiByte(CP_UTF8, 0, ws.c_str(),
      static_cast<int>(ws.size()), nullptr, 0, nullptr, nullptr);
    UniquePtr<char[]> ptr = makeUniquePtr<char[]>(size_needed + 1);
    WideCharToMultiByte(CP_UTF8, 0, ws.c_str(), static_cast<int>(ws.size()),
      ptr.get(), size_needed, nullptr,nullptr);
    ptr[size_needed] = '\0';
    return ptr;
#else
    std::string utf8_str = toString(ws);
    UniquePtr<char[]> ptr = makeUniquePtr<char[]>(utf8_str.size() + 1);
    std::copy(utf8_str.begin(), utf8_str.end(), ptr.get());
    ptr[utf8_str.size()] = '\0';
    return ptr;
#endif
  }

  U8String StrUtil::vFormatString(const char* format, va_list args) {
    va_list args_copy;
    va_copy(args_copy, args); // Copy va_list (args may be used multiple times)
    int size = std::vsnprintf(nullptr, 0, format, args_copy);
    va_end(args_copy);

    if (size < 0) return "";
    U8String result(size + 1, '\0');
    std::vsnprintf(result.data(), size + 1, format, args);
    result.resize(size); // Remove trailing '\0'
    return result;
  }

  U8String StrUtil::formatString(const char* format, ...) {
    va_list args;
    va_start(args, format);
    U8String result = vFormatString(format, args);
    va_end(args);
    return result;
  }

  U8String StrUtil::trim(const U8String& str) {
    size_t first = str.find_first_not_of(" \t");
    if (first == U8String::npos) {
      return "";
    }
    size_t last = str.find_last_not_of(" \t");
    return str.substr(first, (last - first + 1));
  }

  bool StrUtil::replaceFirst(U8String& str, const U8String& from, const U8String& to) {
    size_t start_pos = str.find(from);
    if (start_pos == U8String::npos) {
      return false;
    }
    str.replace(start_pos, from.length(), to);
    return true;
  }

  U8String StrUtil::replaceAll(const U8String& source, const U8String& from, const U8String& to) {
    if (from.empty()) {
      return source;
    }
    std::vector<size_t> positions;
    size_t pos = 0;

    // Collect all match positions
    while ((pos = source.find(from, pos)) != U8String::npos) {
      positions.push_back(pos);
      pos += from.length();
    }

    if (positions.empty()) return source;

    // Calculate result string length
    size_t result_length = source.length() +
                          positions.size() * (to.length() - from.length());

    U8String result;
    result.reserve(result_length);

    size_t last_pos = 0;
    for (size_t p : positions) {
      result.append(source, last_pos, p - last_pos);
      result.append(to);
      last_pos = p + from.length();
    }
    result.append(source, last_pos, source.length() - last_pos);

    return result;
  }

  bool StrUtil::startsWith(const U8String& str, const U8String& prefix) {
    return str.find(prefix) == 0;
  }

  bool StrUtil::endsWith(const U8String& str, const U8String& suffix) {
    return str.size() >= suffix.size() && str.compare(str.size() - suffix.size(), suffix.size(), suffix) == 0;
  }

  bool StrUtil::contains(const U8String& str, const U8String& partial) {
    return str.find(partial) != U8String::npos;
  }

  U8String StrUtil::convertGBKToUTF8(const U8String& str) {
#ifdef _WIN32
    return windowsGBKToUTF8(str);
#elif !defined(ANDROID) && !defined(__ANDROID__)
    return convertEncoding(str, "GBK", "UTF-8");
#else
    return str;
#endif
  }

  U8String StrUtil::convertUTF8ToGBK(const U8String& str) {
#ifdef _WIN32
    return windowsUTF8ToGBK(str);
#elif !defined(ANDROID) && !defined(__ANDROID__)
    return convertEncoding(str, "UTF-8", "GBK");
#else
    return str;
#endif
  }

  int32_t PatternUtil::countCaptureGroups(const U8String& pattern_str, U8String& error) {
    OnigRegex reg;
    OnigErrorInfo einfo;
    OnigUChar error_buf[ONIG_MAX_ERROR_MESSAGE_LEN];
    OnigUChar* pattern = (OnigUChar*)pattern_str.c_str();
    OnigUChar* pattern_end = pattern + strlen((char*)pattern);
    int r = onig_new(&reg, pattern, pattern_end,
                     ONIG_OPTION_DEFAULT, ONIG_ENCODING_UTF8, ONIG_SYNTAX_DEFAULT, &einfo);
    if (r != ONIG_NORMAL) {
      onig_error_code_to_str(error_buf, r, &einfo);
      onig_free(reg);
      error = reinterpret_cast<const char*>(error_buf);
      return 0;
    }
    int number = onig_number_of_captures(reg);
    onig_free(reg);
    return number;
  }

  bool PatternUtil::isMultiLinePattern(const U8String& pattern_str) {
    static std::vector<U8String> multi_line_indicators = {
      R"(\\s\\S)", R"([\\s\\S])", "[^]*", ".*", R"(\\n)"
    };
    for (const auto& indicator : multi_line_indicators) {
      if (pattern_str.find(indicator) != U8String::npos) {
        return true;
      }
    }
    return false;
  }

#ifdef _WIN32
  constexpr static char kPathSeparator = '\\';
#else
  constexpr static char kPathSeparator = '/';
#endif

  namespace fs = std::filesystem;

#ifdef _WIN32
  namespace {
    fs::path utf8ToFsPath(const U8String& path) {
#if defined(__cpp_char8_t)
      return fs::path(std::u8string(reinterpret_cast<const char8_t*>(path.data()), path.size()));
#else
      return fs::u8path(path);
#endif
    }

    U8String fsPathToUtf8(const fs::path& path) {
#if defined(__cpp_char8_t)
      const std::u8string u8 = path.u8string();
      return U8String(reinterpret_cast<const char*>(u8.data()), u8.size());
#else
      return path.u8string();
#endif
    }
  }
#endif

  U8String FileUtil::getPathName(const U8String& path) {
    const size_t index = path.find_last_of(kPathSeparator);
    if (index == U8String::npos) {
      return path;
    }
    return path.substr(index + 1);
  }

  U8String FileUtil::getExtension(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
      return fsPathToUtf8(fs_path.extension());
#else
      fs::path fs_path(path);
      return fs_path.extension().string();
#endif
    } catch (const fs::filesystem_error& ex) {
      return path;
    }
  }

  U8String FileUtil::getParentPath(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
      return fsPathToUtf8(fs_path.parent_path());
#else
      fs::path fs_path(path);
      return fs_path.parent_path().string();
#endif
    } catch (const fs::filesystem_error& ex) {
      return path;
    }
  }

  bool FileUtil::exists(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
#else
      fs::path fs_path(path);
#endif
      return fs::exists(fs_path);
    } catch (const fs::filesystem_error& ex) {
      return false;
    }
  }

  bool FileUtil::mkdirs(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
#else
      fs::path fs_path(path);
#endif
      return fs::create_directories(fs_path);
    } catch (const fs::filesystem_error& ex) {
      return false;
    }
  }

  bool FileUtil::mkdir(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
#else
      fs::path fs_path(path);
#endif
      return fs::create_directory(fs_path);
    } catch (const fs::filesystem_error& ex) {
      return false;
    }
  }

  bool FileUtil::isFile(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
#else
      fs::path fs_path(path);
#endif
      return fs::exists(fs_path) && fs::is_regular_file(fs_path);
    } catch (const fs::filesystem_error& ex) {
      return false;
    }
  }

  bool FileUtil::isDirectory(const U8String& path) {
    try {
#ifdef _WIN32
      fs::path fs_path = utf8ToFsPath(path);
#else
      fs::path fs_path(path);
#endif
      return fs::exists(fs_path) && fs::is_directory(fs_path);
    } catch (const fs::filesystem_error& ex) {
      return false;
    }
  }

  U8String FileUtil::readString(const U8String& path) {
#ifdef _WIN32
    fs::path fs_path = utf8ToFsPath(path);
    std::ifstream in(fs_path, std::ios::binary);
#else
    std::ifstream in(path, std::ios::binary);
#endif
    if (!in) {
      return "";
    }

    in.seekg(0, std::ios::end);
    const std::streamsize size = in.tellg();
    in.seekg(0, std::ios::beg);

    U8String content(size, '\0');
    in.read(&content[0], size);
    in.close();
    return content;
  }

  bool FileUtil::writeString(const U8String& path, const U8String& text) {
#ifdef _WIN32
    fs::path fs_path = utf8ToFsPath(path);
    std::ofstream out(fs_path, std::ios::binary);
#else
    std::ofstream out(path.data(), std::ios::binary);
#endif
    if (!out) {
      return false;
    }
    out.write(text.data(), text.size());
    const bool res = out.good();
    out.close();
    return res;
  }
}
