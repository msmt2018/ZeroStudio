# SweetLine C API 文档（C11 ABI）

本文档介绍 SweetLine 的纯 C11 ABI（`c_sweetline.h`），适用于 C 宿主程序及跨语言 FFI 绑定（Swift、Java 22 Panama FFM、Dart/Flutter、C# P/Invoke、Rust、Go、Python 等）。

---

## 设计原则

- **纯 C11 头文件**：`#include "sweetline/c_sweetline.h"` 仅依赖 `<stdbool.h>`、`<stddef.h>` 与 `<stdint.h>`，无任何 C++ 头文件暴露；所有导出符号均使用 `SL_API` 标记。
- **不透明句柄**：`sl_engine_t`、`sl_analyzer_t` 与 `sl_document_t` 完全隐藏内部 C++ 对象。所有 `*_destroy` 函数均安全支持传入 `NULL`。已有分析器会保留对已编译语法（及绑定文档）的共享所有权，即使提前销毁 `sl_engine_t` 或 `sl_document_t`，正在运行的 `sl_analyzer_t` 依然有效。
- **调用方持有并复用的输出缓冲区（零库侧分配）**：SweetLine 绝不返回需要库侧释放的堆内存缓冲区，而是由调用方提供可跨帧复用的输出缓冲（`sl_highlight_out_t`、`sl_int_buffer_t`、`sl_token_t*`、`char*`、`sl_style_t*`）。当容量不足时，函数会将所需的元素数/字节数写入输出长度字段并返回 `SL_ERR_BUFFER_TOO_SMALL`，从而在稳态渲染帧中实现零堆分配。
- **调用方持有错误详情（`sl_error_info_t`）**：语法编译函数将错误码与以 `\0` 结尾的诊断消息（最多 255 字节）写入可选的调用方 `sl_error_info_t*`，彻底避免库管理或线程局部错误字符串的生命周期问题。
- **线程安全**：语法编译完成后，`sl_engine_t` 为不可变对象，可跨多线程并发读取；每个 `sl_analyzer_t` 与 `sl_document_t` 由单线程独占；`sl_budget_t::cancel_flag`（`const volatile int32_t*`）可由其他线程写入非零值以协作取消正在执行的分析。

---

## 头文件与不透明句柄

```c
#include "sweetline/c_sweetline.h"

typedef struct sl_engine_s*   sl_engine_t;    // 语法编译器、样式注册表与一次性分析门面
typedef struct sl_analyzer_s* sl_analyzer_t;  // 增量文档分析器
typedef struct sl_document_s* sl_document_t;  // 内置 1024 行分块文档
```

---

## 枚举与位标志

### 错误码（`sl_error_t`）

```c
typedef enum sl_error {
  SL_OK                             =   0, // 操作成功
  SL_ERR_INVALID_HANDLE             =   1, // 空指针或无效句柄
  SL_ERR_INVALID_ARG                =   2, // 空指针或非法参数
  SL_ERR_SYNTAX_NOT_FOUND           =   3, // 未在引擎中找到请求的语法名或文件名路由
  SL_ERR_BUFFER_TOO_SMALL           =   4, // 调用方输出缓冲不足；所需大小已写入输出计数/长度字段

  SL_ERR_JSON_PROPERTY_MISSED       =  -1, // 编译时缺少必需的 JSON 属性
  SL_ERR_JSON_PROPERTY_INVALID      =  -2, // JSON 属性类型或取值非法
  SL_ERR_PATTERN_INVALID            =  -3, // 正则表达式编译失败
  SL_ERR_STATE_INVALID              =  -4, // 状态定义或导入上下文无效
  SL_ERR_JSON_INVALID               =  -5, // 输入文本不是合法 JSON
  SL_ERR_FILE_NOT_EXISTS            =  -6, // 语法文件路径不存在
  SL_ERR_FILE_INVALID               =  -7, // 语法文件为空或不可读
  SL_ERR_IMPORT_SYNTAX_NOT_FOUND    =  -8, // 导入的语法尚未在引擎中编译
  SL_ERR_STATE_REFERENCE_NOT_FOUND  =  -9, // 引用的词法状态不存在
  SL_ERR_INLINE_STYLE_REF_NOT_FOUND = -10  // 引用的内联样式未在 styles[] 中声明
} sl_error_t;
```

### 列坐标单位、推进状态与高亮模式

```c
typedef enum sl_column_unit {
  SL_COL_UTF8_BYTES       = 0, // UTF-8 字节偏移（零开销 O(1)）
  SL_COL_UTF8_CODEPOINTS  = 1, // Unicode 码点偏移
  SL_COL_UTF16_CODE_UNITS = 2  // UTF-16 码元偏移（BMP 计 1，增补平面/Emoji 计 2）
} sl_column_unit_t;

typedef enum sl_advance_status {
  SL_ADVANCE_COMPLETE        = 0, // 目标范围已全部分析完成
  SL_ADVANCE_BUDGET_EXCEEDED = 1, // 因行数、字节数或时间预算耗尽而提前停止
  SL_ADVANCE_CANCELLED       = 2  // 因 cancel_flag 变为非零而提前停止
} sl_advance_status_t;

typedef enum sl_highlight_mode {
  SL_HIGHLIGHT_EXACT       = 0, // 在预算内严格将精确前沿推进至视口末尾
  SL_HIGHLIGHT_APPROXIMATE = 1  // 若精确前沿落后，立即基于局部回溯做近似高亮
} sl_highlight_mode_t;
```

### 位标志宏

```c
#define SL_STYLE_BOLD          1U  // sl_style_t::flags 粗体位
#define SL_STYLE_ITALIC        2U  // sl_style_t::flags 斜体位
#define SL_STYLE_STRIKETHROUGH 4U  // sl_style_t::flags 删除线位

#define SL_LINE_FLAG_TRUNCATED 1U  // sl_line_entry_t::flags：该行因超出 max_line_bytes 被截断
```

---

## 数据结构

```c
// 调用方持有的编译错误详情缓冲
typedef struct sl_error_info {
  sl_error_t code;
  char message[256];               // 以 '\0' 结尾的诊断消息（超过 255 字节会截断）
} sl_error_info_t;

// 静态视觉样式条目（ARGB 颜色与字体位掩码）
typedef struct sl_style {
  int32_t foreground;              // 0xAARRGGBB（0 表示未指定）
  int32_t background;              // 0xAARRGGBB（0 表示未指定）
  uint16_t flags;                  // SL_STYLE_BOLD | SL_STYLE_ITALIC | SL_STYLE_STRIKETHROUGH
  uint16_t reserved;
} sl_style_t;

// 紧凑 12 字节高亮 Token（与 C++ sweetline::Token 二进制布局完全一致）
typedef struct sl_token {
  uint32_t start;                  // 按请求 sl_column_unit_t 计算的起始列
  uint32_t length;                 // 按请求 sl_column_unit_t 计算的长度
  uint16_t style_id;               // 数值样式 ID（0 表示默认/无样式）
  uint16_t flags;                  // 保留位标志
} sl_token_t;

// 单行切片元数据，索引到 sl_highlight_out_t::tokens
typedef struct sl_line_entry {
  uint32_t token_offset;           // 在 sl_highlight_out_t::tokens 中的起始下标
  uint32_t token_count;            // 本行 Token 数量
  uint32_t end_state;              // 行尾内部化词法状态/栈 ID
  uint8_t flags;                   // SL_LINE_FLAG_* 位掩码
  uint8_t _pad[3];
} sl_line_entry_t;

// 宿主编辑器实现的零拷贝外部行回调表
typedef struct sl_line_source {
  void* user_data;                 // 宿主不透明上下文（生命周期需长于 analyzer）
  uint32_t (*line_count)(void* user_data);
  bool (*read_line)(void* user_data, uint32_t line, const char** out_ptr, size_t* out_len);
} sl_line_source_t;

// 宿主文本变更后通知的行拓扑编辑描述符
typedef struct sl_line_edit {
  uint32_t start_line;             // 首个受影响行（含）
  uint32_t old_end_line;           // 编辑前最后一个受影响行（含）
  uint32_t new_end_line;           // 编辑后最后一个受影响行（含）
} sl_line_edit_t;

// sl_document_patch 使用的半开文本范围
typedef struct sl_range {
  uint32_t start_line;
  uint32_t start_col;
  uint32_t end_line;
  uint32_t end_col;
} sl_range_t;

// 协作预算与取消令牌（传 NULL 表示不限预算且不可取消）
typedef struct sl_budget {
  uint32_t max_lines;              // 0 表示不限
  uint32_t max_bytes;              // 0 表示不限
  uint64_t max_microseconds;       // 0 表示不限
  const volatile int32_t* cancel_flag; // 非零时取消执行
} sl_budget_t;

// 分析器配置（传 NULL 使用默认值：tab_size=4, max_line_bytes=16384,
// regex_retry_limit=100000, approximate_lookback=64, 启用缩进划线与括号匹配）
typedef struct sl_analyzer_config {
  int32_t tab_size;                // <= 0 时默认按 4 处理
  uint32_t max_line_bytes;         // 0 表示不截断
  uint64_t regex_retry_limit;      // 0 使用库默认值
  uint32_t approximate_lookback;
  bool enable_indent_guides;
  bool enable_bracket_pairs;
} sl_analyzer_config_t;

// sl_analyzer_apply_edits 返回摘要
typedef struct sl_edit_result {
  bool converged;
  uint32_t dirty_start_line;
  uint32_t dirty_line_count;
  uint32_t exact_frontier_line;
} sl_edit_result_t;

// sl_analyzer_advance_highlight / sl_analyzer_advance_structure 推进进度输出
typedef struct sl_advance_result {
  sl_advance_status_t status;
  uint32_t exact_frontier_line;
  uint32_t processed_lines;
  bool has_state_change;
  uint32_t changed_start_line;
  uint32_t changed_line_count;
} sl_advance_result_t;

// sl_analyzer_query_highlight 查询选项（传 NULL 默认 UTF8_BYTES、APPROXIMATE、不限预算）
typedef struct sl_highlight_options {
  sl_column_unit_t column_unit;
  sl_highlight_mode_t mode;
  sl_budget_t budget;
} sl_highlight_options_t;

// 调用方持有并复用的高亮查询输出缓冲区
typedef struct sl_highlight_out {
  sl_line_entry_t* lines;
  uint32_t lines_capacity;
  uint32_t lines_count;            // 已写入数量（返回 SL_ERR_BUFFER_TOO_SMALL 时为所需数量）
  sl_token_t* tokens;
  uint32_t tokens_capacity;
  uint32_t tokens_count;           // 已写入数量（返回 SL_ERR_BUFFER_TOO_SMALL 时为所需数量）
  uint32_t start_line;
  uint32_t total_line_count;
  uint32_t exact_frontier_line;
  sl_advance_status_t status;
  bool is_approximate;
} sl_highlight_out_t;

// 调用方持有并复用的 int32 缓冲区（用于缩进划线与括号匹配查询）
typedef struct sl_int_buffer {
  int32_t* data;                   // 探测所需长度时可传 NULL
  uint32_t capacity;               // 以 int32 元素计的已分配容量
  uint32_t length;                 // 已写入长度（返回 SL_ERR_BUFFER_TOO_SMALL 时为所需长度）
} sl_int_buffer_t;

// sl_analyzer_find_matching_bracket 返回的配对括号坐标
typedef struct sl_bracket_match {
  uint32_t self_line;
  uint32_t self_col;
  uint32_t self_len;
  uint32_t partner_line;
  uint32_t partner_col;
  uint32_t partner_len;
} sl_bracket_match_t;
```

---

## 函数参考（全部 34 个 `sl_*` 函数）

### 1. 引擎管理（9 个函数）

```c
SL_API sl_engine_t sl_engine_create(void);
SL_API void        sl_engine_destroy(sl_engine_t engine);

SL_API sl_error_t  sl_engine_define_macro(sl_engine_t engine, const char* name);
SL_API sl_error_t  sl_engine_undefine_macro(sl_engine_t engine, const char* name);

SL_API sl_error_t  sl_engine_register_style(sl_engine_t engine, const char* name, int32_t style_id);
SL_API const char* sl_engine_style_name(sl_engine_t engine, int32_t style_id);

SL_API sl_error_t  sl_engine_compile_json(sl_engine_t engine, const char* json, bool inline_style,
                                          sl_error_info_t* out_error);
SL_API sl_error_t  sl_engine_compile_file(sl_engine_t engine, const char* path, bool inline_style,
                                          sl_error_info_t* out_error);

SL_API sl_error_t  sl_engine_get_palette(sl_engine_t engine, const char* syntax_name,
                                         sl_style_t* out_styles, uint32_t capacity,
                                         uint32_t* out_count, bool* out_has_inline);
```

说明：
- `sl_engine_style_name` 返回的字符串指针在 `engine` 生命周期内保持有效（直到该 `style_id` 被重新注册）；若 `engine` 无效则返回 `NULL`。
- `sl_engine_get_palette` 传入 `out_styles == NULL` 时会将调色板大小写入 `*out_count`（并将内联标记写入 `*out_has_inline`）后返回 `SL_OK`；若 `out_styles != NULL` 且 `capacity < *out_count` 则返回 `SL_ERR_BUFFER_TOO_SMALL`。

### 2. 一次性无状态分析（4 个函数）

所有 `syntax_or_file` 参数均优先按精确语法名称查找，未命中时回退至文件名路由（`fileNames` > 最长 `fileSuffixes` > 最高特异性 `fileNamePatterns`）。

```c
SL_API sl_error_t sl_engine_highlight_text(sl_engine_t engine, const char* syntax_or_file,
                                           const char* text, size_t text_len,
                                           sl_column_unit_t column_unit,
                                           sl_highlight_out_t* out);

SL_API sl_error_t sl_engine_analyze_line(sl_engine_t engine, const char* syntax_or_file,
                                         const char* line_text, size_t line_len,
                                         uint32_t start_state, sl_column_unit_t column_unit,
                                         sl_token_t* out_tokens, uint32_t tokens_capacity,
                                         uint32_t* out_tokens_count,
                                         uint32_t* out_end_state, bool* out_truncated);

SL_API sl_error_t sl_engine_analyze_indent_guides(sl_engine_t engine, const char* syntax_or_file,
                                                  const char* text, size_t text_len,
                                                  int32_t tab_size, sl_int_buffer_t* out_buf);

SL_API sl_error_t sl_engine_analyze_bracket_pairs(sl_engine_t engine, const char* syntax_or_file,
                                                  const char* text, size_t text_len,
                                                  sl_column_unit_t column_unit,
                                                  sl_int_buffer_t* out_buf);
```

### 3. 增量分析器（13 个函数）

```c
// 创建与销毁
SL_API sl_analyzer_t sl_analyzer_create(sl_engine_t engine, const char* file_name,
                                        const sl_line_source_t* source,
                                        const sl_analyzer_config_t* config);

SL_API sl_analyzer_t sl_analyzer_create_by_syntax(sl_engine_t engine, const char* syntax_name,
                                                  const sl_line_source_t* source,
                                                  const sl_analyzer_config_t* config);

SL_API sl_analyzer_t sl_analyzer_create_for_document(sl_engine_t engine, const char* syntax_or_file,
                                                     sl_document_t document,
                                                     const sl_analyzer_config_t* config);

SL_API void          sl_analyzer_destroy(sl_analyzer_t analyzer);

// 编辑通知与预算化前沿推进
SL_API sl_error_t sl_analyzer_apply_edits(sl_analyzer_t analyzer, const sl_line_edit_t* edits,
                                          size_t count, const sl_budget_t* local_budget,
                                          sl_edit_result_t* out_result);

SL_API sl_error_t sl_analyzer_advance_highlight(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget,
                                                sl_advance_result_t* out_result);

SL_API sl_error_t sl_analyzer_advance_structure(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget,
                                                sl_advance_result_t* out_result);

// 视口查询与 O(log N) 括号查找
SL_API sl_error_t sl_analyzer_query_highlight(sl_analyzer_t analyzer, uint32_t start_line,
                                              uint32_t line_count,
                                              const sl_highlight_options_t* options,
                                              sl_highlight_out_t* out);

SL_API sl_error_t sl_analyzer_query_indent_guides(sl_analyzer_t analyzer, uint32_t start_line,
                                                  uint32_t line_count,
                                                  const sl_budget_t* budget,
                                                  sl_int_buffer_t* out_buf);

SL_API sl_error_t sl_analyzer_query_bracket_pairs(sl_analyzer_t analyzer, uint32_t start_line,
                                                  uint32_t line_count,
                                                  sl_column_unit_t column_unit,
                                                  const sl_budget_t* budget,
                                                  sl_int_buffer_t* out_buf);

SL_API bool       sl_analyzer_find_matching_bracket(sl_analyzer_t analyzer, uint32_t line,
                                                    uint32_t col, sl_column_unit_t column_unit,
                                                    const sl_budget_t* budget,
                                                    sl_bracket_match_t* out_match);

// 前沿查询
SL_API uint32_t   sl_analyzer_highlight_frontier(sl_analyzer_t analyzer);
SL_API uint32_t   sl_analyzer_structure_frontier(sl_analyzer_t analyzer);
```

说明：
- 调用 `sl_analyzer_create` / `sl_analyzer_create_by_syntax` 时，`sl_line_source_t` 回调表按值拷贝，但 `user_data` 指向的宿主对象生命周期需长于分析器；`read_line` 返回的指针需保持有效直到同线程下一次调用 `read_line`。
- 调用 `sl_analyzer_create_for_document` 时，`syntax_or_file` 传 `NULL`（或 `""`）会自动按文档 URI 路由语法。
- 调用 `sl_analyzer_apply_edits` 时，`local_budget` 传 `NULL` 会使用默认局部收敛预算 `{16 行, 0 字节, 150 微秒, NULL}`；传入全零 `sl_budget_t`（`{0, 0, 0, NULL}`）则延后所有推进。
- 调用 `sl_analyzer_query_highlight` 时，`options` 传 `NULL` 默认使用 `SL_COL_UTF8_BYTES`、`SL_HIGHLIGHT_APPROXIMATE` 与不限预算。

### 4. 内置文档（8 个函数）

```c
SL_API sl_document_t sl_document_create(const char* uri, const char* text, size_t text_len);
SL_API sl_error_t    sl_document_set_text(sl_document_t doc, const char* text, size_t text_len);
SL_API uint32_t      sl_document_line_count(sl_document_t doc);
SL_API const char*   sl_document_get_uri(sl_document_t doc);

SL_API sl_error_t    sl_document_get_text(sl_document_t doc, char* out_buf, size_t capacity,
                                          size_t* out_len);
SL_API sl_error_t    sl_document_get_line(sl_document_t doc, uint32_t line, char* out_buf,
                                          size_t capacity, size_t* out_len);

SL_API sl_error_t    sl_document_patch(sl_document_t doc, sl_range_t range,
                                       const char* new_text, size_t new_text_len,
                                       sl_column_unit_t column_unit,
                                       sl_line_edit_t* out_edit);

SL_API void          sl_document_destroy(sl_document_t doc);
```

说明：
- `sl_document_get_text` 与 `sl_document_get_line` 写入**不含 `\0` 终止符**的原始 UTF-8 字节，并将精确字节数写入 `*out_len`；传 `out_buf = NULL, capacity = 0` 可探测所需字节长度（非空时返回 `SL_ERR_BUFFER_TOO_SMALL`）。
- 使用 `sl_document_patch` 修改文档后，请将输出的 `sl_line_edit_t` 传给 `sl_analyzer_apply_edits`。

---

## `sl_int_buffer_t` 二进制布局

缩进划线与括号匹配接口均将结果序列化写入调用方持有的 `sl_int_buffer_t`（`int32_t* data`、`uint32_t capacity`、`uint32_t length`）。当 `data == NULL` 或 `capacity < length` 时，函数会将精确所需的 `int32_t` 元素个数写入 `out_buf->length` 并返回 `SL_ERR_BUFFER_TOO_SMALL`。

### 缩进划线（IndentGuides）布局

由 `sl_engine_analyze_indent_guides` 与 `sl_analyzer_query_indent_guides` 生成：

```text
头部（4 个 int32）：
  data[0] = guide_count
  data[1] = line_state_count
  data[2] = start_line
  data[3] = total_line_count

划线记录（重复 guide_count 次；每条变长 = 8 + branch_count * 2）：
  [0] column
  [1] start_line
  [2] end_line
  [3] nesting_level
  [4] scope_rule_id       （-1 表示纯缩进回退划线）
  [5] continues_before    （0 或 1）
  [6] continues_after     （0 或 1）
  [7] branch_count
  [8 .. 8 + branch_count*2 - 1] 重复 branch_count 次：(branch_line, branch_col)

可见行状态记录（重复 line_state_count 次；每条定长 = 4）：
  [0] nesting_level
  [1] scope_state         （0 = START, 1 = END, 2 = CONTENT）
  [2] scope_column
  [3] indent_level
```

### 括号对（BracketPairs）布局

由 `sl_engine_analyze_bracket_pairs` 与 `sl_analyzer_query_bracket_pairs` 生成：

```text
头部（4 个 int32）：
  data[0] = start_line
  data[1] = total_line_count
  data[2] = visible_line_count
  data[3] = token_stride          （固定为 8）

每可见行（重复 visible_line_count 次）：
  [0] token_count
  随后紧跟 token_count * 8 个 int32：

每个括号 Token（8 个 int32）：
  [0] start_col
  [1] end_col
  [2] depth               （0 起始嵌套深度）
  [3] kind                （0 = OPEN, 1 = CLOSE）
  [4] state               （0 = MATCHED, 1 = UNMATCHED, 2 = UNKNOWN）
  [5] partner_line        （仅当 state == 0 时有效）
  [6] partner_start_col   （仅当 state == 0 时有效）
  [7] partner_end_col     （仅当 state == 0 时有效）
```

---

## 可编译 C11 完整示例

### 示例 1：一次性文本高亮（带 `SL_ERR_BUFFER_TOO_SMALL` 自动扩容重试）

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

int main(void) {
  sl_engine_t engine = sl_engine_create();
  if (!engine) return 1;

  sl_engine_register_style(engine, "keyword", 1);
  sl_engine_register_style(engine, "string", 2);
  sl_engine_register_style(engine, "comment", 3);

  sl_error_info_t err_info = {0};
  sl_error_t err = sl_engine_compile_file(engine, "syntaxes/cpp.json", false, &err_info);
  if (err != SL_OK) {
    fprintf(stderr, "Compile failed (%d): %s\n", (int)err_info.code, err_info.message);
    sl_engine_destroy(engine);
    return 1;
  }

  const char* code = "int main() {\n  return 0;\n}\n";
  size_t code_len = strlen(code);

  /* 调用方持有并复用的缓冲区（零库侧堆分配） */
  uint32_t lines_cap = 16;
  uint32_t tokens_cap = 64;
  sl_line_entry_t* lines_buf = (sl_line_entry_t*)malloc(lines_cap * sizeof(sl_line_entry_t));
  sl_token_t* tokens_buf = (sl_token_t*)malloc(tokens_cap * sizeof(sl_token_t));

  sl_highlight_out_t out = {0};
  out.lines = lines_buf;
  out.lines_capacity = lines_cap;
  out.tokens = tokens_buf;
  out.tokens_capacity = tokens_cap;

  err = sl_engine_highlight_text(engine, "main.cpp", code, code_len, SL_COL_UTF8_CODEPOINTS, &out);
  if (err == SL_ERR_BUFFER_TOO_SMALL) {
    lines_cap = out.lines_count;
    tokens_cap = out.tokens_count;
    lines_buf = (sl_line_entry_t*)realloc(lines_buf, lines_cap * sizeof(sl_line_entry_t));
    tokens_buf = (sl_token_t*)realloc(tokens_buf, tokens_cap * sizeof(sl_token_t));
    out.lines = lines_buf;
    out.lines_capacity = lines_cap;
    out.tokens = tokens_buf;
    out.tokens_capacity = tokens_cap;
    err = sl_engine_highlight_text(engine, "main.cpp", code, code_len, SL_COL_UTF8_CODEPOINTS, &out);
  }

  if (err == SL_OK) {
    for (uint32_t i = 0; i < out.lines_count; ++i) {
      sl_line_entry_t le = out.lines[i];
      for (uint32_t j = 0; j < le.token_count; ++j) {
        sl_token_t tok = out.tokens[le.token_offset + j];
        printf("line=%u start=%u len=%u style=%s\n",
               out.start_line + i, tok.start, tok.length,
               sl_engine_style_name(engine, tok.style_id));
      }
    }
  }

  free(lines_buf);
  free(tokens_buf);
  sl_engine_destroy(engine);
  return err == SL_OK ? 0 : 1;
}
```

### 示例 2：内置 `sl_document_t` + 增量 `sl_analyzer_t`

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

int main(void) {
  sl_engine_t engine = sl_engine_create();
  sl_engine_register_style(engine, "keyword", 1);

  sl_error_info_t err_info = {0};
  if (sl_engine_compile_file(engine, "syntaxes/cpp.json", false, &err_info) != SL_OK) {
    fprintf(stderr, "Compile error: %s\n", err_info.message);
    sl_engine_destroy(engine);
    return 1;
  }

  const char* src = "void f() {\n  int x = 1;\n}\n";
  sl_document_t doc = sl_document_create("demo.cpp", src, strlen(src));

  /* syntax_or_file 传 NULL 自动根据文档 URI 路由语法 */
  sl_analyzer_t analyzer = sl_analyzer_create_for_document(engine, NULL, doc, NULL);
  if (!analyzer) {
    sl_document_destroy(doc);
    sl_engine_destroy(engine);
    return 1;
  }

  /* 修补第 1 行："1" -> "42" 并通知分析器 */
  sl_range_t patch_range = {1, 10, 1, 11};
  sl_line_edit_t edit = {0};
  sl_document_patch(doc, patch_range, "42", 2, SL_COL_UTF8_CODEPOINTS, &edit);

  sl_edit_result_t edit_res = {0};
  sl_analyzer_apply_edits(analyzer, &edit, 1, NULL, &edit_res);

  /* 查询可见行 [0, 3) 的高亮结果 */
  sl_line_entry_t lines[8];
  sl_token_t tokens[64];
  sl_highlight_out_t out = {0};
  out.lines = lines;
  out.lines_capacity = 8;
  out.tokens = tokens;
  out.tokens_capacity = 64;

  sl_highlight_options_t opts = {0};
  opts.column_unit = SL_COL_UTF8_CODEPOINTS;
  opts.mode = SL_HIGHLIGHT_EXACT;
  sl_analyzer_query_highlight(analyzer, 0, 3, &opts, &out);

  /* 两步探测并填充缩进划线缓冲区 */
  sl_int_buffer_t ig_buf = {NULL, 0, 0};
  sl_error_t ig_err = sl_analyzer_query_indent_guides(analyzer, 0, 3, NULL, &ig_buf);
  if (ig_err == SL_ERR_BUFFER_TOO_SMALL) {
    ig_buf.data = (int32_t*)malloc(ig_buf.length * sizeof(int32_t));
    ig_buf.capacity = ig_buf.length;
    ig_err = sl_analyzer_query_indent_guides(analyzer, 0, 3, NULL, &ig_buf);
  }
  if (ig_err == SL_OK) {
    printf("guides=%d line_states=%d\n", ig_buf.data[0], ig_buf.data[1]);
  }
  free(ig_buf.data);

  /* O(log N) 查找 (0, 9) 处 '{' 的配对括号 */
  sl_bracket_match_t match = {0};
  if (sl_analyzer_find_matching_bracket(analyzer, 0, 9, SL_COL_UTF8_CODEPOINTS, NULL, &match)) {
    printf("Matched '{' with '}' at line=%u col=%u\n", match.partner_line, match.partner_col);
  }

  sl_analyzer_destroy(analyzer);
  sl_document_destroy(doc);
  sl_engine_destroy(engine);
  return 0;
}
```

### 示例 3：自定义零拷贝 `sl_line_source_t` + `SL_ERR_BUFFER_TOO_SMALL` 重试

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

typedef struct host_lines {
  const char** items;
  uint32_t count;
} host_lines_t;

static uint32_t host_line_count(void* user_data) {
  const host_lines_t* h = (const host_lines_t*)user_data;
  return h->count;
}

static bool host_read_line(void* user_data, uint32_t line, const char** out_ptr, size_t* out_len) {
  const host_lines_t* h = (const host_lines_t*)user_data;
  if (line >= h->count) return false;
  *out_ptr = h->items[line];
  *out_len = strlen(h->items[line]);
  return true;
}

int main(void) {
  sl_engine_t engine = sl_engine_create();
  sl_engine_register_style(engine, "keyword", 1);
  if (sl_engine_compile_file(engine, "syntaxes/cpp.json", false, NULL) != SL_OK) {
    sl_engine_destroy(engine);
    return 1;
  }

  const char* raw_lines[] = {
      "int add(int a, int b) {",
      "  return a + b;",
      "}"
  };
  host_lines_t host = {raw_lines, 3};

  sl_line_source_t source = {
      .user_data = &host,
      .line_count = host_line_count,
      .read_line = host_read_line
  };

  sl_analyzer_config_t cfg = {
      .tab_size = 4,
      .max_line_bytes = 16384,
      .regex_retry_limit = 100000,
      .approximate_lookback = 64,
      .enable_indent_guides = true,
      .enable_bracket_pairs = true
  };

  sl_analyzer_t analyzer = sl_analyzer_create(engine, "math.cpp", &source, &cfg);
  if (!analyzer) {
    sl_engine_destroy(engine);
    return 1;
  }

  /* 带跨线程可选 cancel_flag 的预算推进 */
  volatile int32_t cancel_flag = 0;
  sl_budget_t budget = {
      .max_lines = 512,
      .max_bytes = 0,
      .max_microseconds = 2000,
      .cancel_flag = &cancel_flag
  };
  sl_advance_result_t adv = {0};
  sl_analyzer_advance_highlight(analyzer, host.count - 1, &budget, &adv);

  /* 先以 0 容量探测所需缓冲区大小（触发 SL_ERR_BUFFER_TOO_SMALL），再分配并重试 */
  sl_highlight_out_t out = {0};
  sl_highlight_options_t opts = {
      .column_unit = SL_COL_UTF8_BYTES,
      .mode = SL_HIGHLIGHT_EXACT,
      .budget = {0, 0, 0, &cancel_flag}
  };

  sl_error_t err = sl_analyzer_query_highlight(analyzer, 0, host.count, &opts, &out);
  if (err == SL_ERR_BUFFER_TOO_SMALL) {
    out.lines = (sl_line_entry_t*)malloc(out.lines_count * sizeof(sl_line_entry_t));
    out.lines_capacity = out.lines_count;
    out.tokens = (sl_token_t*)malloc(out.tokens_count * sizeof(sl_token_t));
    out.tokens_capacity = out.tokens_count;
    err = sl_analyzer_query_highlight(analyzer, 0, host.count, &opts, &out);
  }

  if (err == SL_OK) {
    printf("Highlighted %u lines (%u tokens), frontier=%u\n",
           out.lines_count, out.tokens_count, out.exact_frontier_line);
  }

  free(out.lines);
  free(out.tokens);
  sl_analyzer_destroy(analyzer);
  sl_engine_destroy(engine);
  return err == SL_OK ? 0 : 1;
}
```
