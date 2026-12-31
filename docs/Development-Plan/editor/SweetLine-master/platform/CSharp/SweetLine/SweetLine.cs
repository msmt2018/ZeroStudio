using System.Runtime.InteropServices;
using System.Text;

namespace SweetLine;

/// <summary>
/// External line provider interface implemented by host editors for zero-copy incremental analysis.
/// </summary>
public interface ILineSource {
	/// <summary>Current total number of lines in the host document.</summary>
	uint LineCount { get; }

	/// <summary>
	/// Returns the text of zero-based <paramref name="line"/> excluding trailing <c>\r</c> and <c>\n</c>,
	/// or <see langword="null"/> if <paramref name="line"/> is out of range.
	/// </summary>
	string? ReadLine(uint line);
}

/// <summary>
/// Built-in chunked document with O(1) local patching and preserved line endings.
/// </summary>
public sealed class Document : IDisposable {
	private IntPtr _handle;
	private int _disposed;

	/// <summary>
	/// Creates a built-in document with the given URI and initial content.
	/// </summary>
	/// <param name="uri">Document URI or file name used for syntax routing.</param>
	/// <param name="content">Initial text content.</param>
	public Document(string uri, string content = "") {
		ArgumentNullException.ThrowIfNull(uri);
		ArgumentNullException.ThrowIfNull(content);

		SweetLineNative.Initialize();
		byte[]? utf8 = Utf8Helper.Encode(content, out nuint byteLen);
		_handle = SweetLineNative.DocumentCreate(uri, utf8, byteLen);
		if (_handle == IntPtr.Zero) {
			throw new InvalidOperationException("Failed to create SweetLine document.");
		}
	}

	~Document() {
		Dispose(false);
	}

	/// <summary>
	/// Gets the document URI or file name.
	/// </summary>
	public string Uri {
		get {
			EnsureOpen();
			IntPtr ptr = SweetLineNative.DocumentGetUri(_handle);
			return ptr == IntPtr.Zero ? string.Empty : Marshal.PtrToStringUTF8(ptr) ?? string.Empty;
		}
	}

	/// <summary>
	/// Gets the current total line count of the document.
	/// </summary>
	public uint LineCount {
		get {
			EnsureOpen();
			return SweetLineNative.DocumentLineCount(_handle);
		}
	}

	/// <summary>
	/// Replaces the entire text content of the document.
	/// </summary>
	public void SetText(string content) {
		ArgumentNullException.ThrowIfNull(content);
		EnsureOpen();

		byte[]? utf8 = Utf8Helper.Encode(content, out nuint byteLen);
		int error = SweetLineNative.DocumentSetText(_handle, utf8, byteLen);
		SweetLineNative.ThrowIfError(error, "set document text");
	}

	/// <summary>
	/// Returns the complete text of the document including preserved line endings.
	/// </summary>
	public string GetText() {
		EnsureOpen();

		int error = SweetLineNative.DocumentGetText(_handle, null, 0, out nuint requiredLen);
		if (error == SweetLineNative.Ok && requiredLen == 0) {
			return string.Empty;
		}

		if (error != SweetLineNative.ErrBufferTooSmall) {
			SweetLineNative.ThrowIfError(error, "probe document text length");
		}

		byte[] buffer = new byte[(int)requiredLen];
		error = SweetLineNative.DocumentGetText(_handle, buffer, (nuint)buffer.Length, out nuint actualLen);
		SweetLineNative.ThrowIfError(error, "get document text");
		return Encoding.UTF8.GetString(buffer, 0, (int)actualLen);
	}

	/// <summary>
	/// Returns the text of a single zero-based line excluding trailing line endings.
	/// </summary>
	public string GetLine(uint line) {
		EnsureOpen();

		int error = SweetLineNative.DocumentGetLine(_handle, line, null, 0, out nuint requiredLen);
		if (error == SweetLineNative.ErrInvalidArg) {
			throw new ArgumentOutOfRangeException(nameof(line), line, "Line index is out of range.");
		}

		if (error == SweetLineNative.Ok && requiredLen == 0) {
			return string.Empty;
		}

		if (error != SweetLineNative.ErrBufferTooSmall) {
			SweetLineNative.ThrowIfError(error, "probe document line length");
		}

		byte[] buffer = new byte[(int)requiredLen];
		error = SweetLineNative.DocumentGetLine(_handle, line, buffer, (nuint)buffer.Length, out nuint actualLen);
		SweetLineNative.ThrowIfError(error, "get document line");
		return Encoding.UTF8.GetString(buffer, 0, (int)actualLen);
	}

	/// <summary>
	/// Replaces the half-open text range <paramref name="range"/> with <paramref name="newText"/>
	/// and returns the resulting <see cref="LineEdit"/> descriptor for <see cref="Analyzer.ApplyEdit"/>.
	/// </summary>
	public LineEdit Patch(TextRange range, string newText, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		ArgumentNullException.ThrowIfNull(newText);
		EnsureOpen();

		SweetLineNative.SlRange nativeRange = new() {
			StartLine = range.Start.Line,
			StartCol = range.Start.Column,
			EndLine = range.End.Line,
			EndCol = range.End.Column
		};
		byte[]? utf8 = Utf8Helper.Encode(newText, out nuint byteLen);
		int error = SweetLineNative.DocumentPatch(_handle, nativeRange, utf8, byteLen, columnUnit, out SweetLineNative.SlLineEdit edit);
		SweetLineNative.ThrowIfError(error, "patch document");
		return new LineEdit(edit.StartLine, edit.OldEndLine, edit.NewEndLine);
	}

	/// <summary>
	/// Closes and releases the native document handle.
	/// </summary>
	public void Close() => Dispose();

	/// <summary>
	/// Releases native resources associated with this document.
	/// </summary>
	public void Dispose() {
		Dispose(true);
		GC.SuppressFinalize(this);
	}

	internal IntPtr GetHandleOrThrow() {
		EnsureOpen();
		return _handle;
	}

	private void Dispose(bool disposing) {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		IntPtr handle = Interlocked.Exchange(ref _handle, IntPtr.Zero);
		if (handle != IntPtr.Zero) {
			try {
				SweetLineNative.DocumentDestroy(handle);
			} catch when (!disposing) {
			}
		}
	}

	private void EnsureOpen() {
		if (Volatile.Read(ref _disposed) != 0 || _handle == IntPtr.Zero) {
			throw new ObjectDisposedException(nameof(Document));
		}
	}
}

/// <summary>
/// SweetLine grammar compiler, style registry, analyzer factory, and one-shot highlighting facade.
/// </summary>
public sealed class Engine : IDisposable {
	private IntPtr _handle;
	private int _disposed;

	/// <summary>
	/// Creates a new SweetLine engine instance.
	/// </summary>
	public Engine() {
		SweetLineNative.Initialize();
		_handle = SweetLineNative.EngineCreate();
		if (_handle == IntPtr.Zero) {
			throw new InvalidOperationException("Failed to create SweetLine engine.");
		}
	}

	~Engine() {
		Dispose(false);
	}

	/// <summary>
	/// Defines a compile-time macro evaluated by <c>#ifdef</c> directives in syntax <c>importSyntax</c> rules.
	/// </summary>
	public void DefineMacro(string name) {
		ArgumentNullException.ThrowIfNull(name);
		EnsureOpen();

		int error = SweetLineNative.EngineDefineMacro(_handle, name);
		SweetLineNative.ThrowIfError(error, "define macro");
	}

	/// <summary>
	/// Undefines a previously defined compile-time macro.
	/// </summary>
	public void UndefineMacro(string name) {
		ArgumentNullException.ThrowIfNull(name);
		EnsureOpen();

		int error = SweetLineNative.EngineUndefineMacro(_handle, name);
		SweetLineNative.ThrowIfError(error, "undefine macro");
	}

	/// <summary>
	/// Registers a style name-to-ID mapping in the engine's shared style table.
	/// </summary>
	public void RegisterStyle(string name, int styleId) {
		ArgumentNullException.ThrowIfNull(name);
		EnsureOpen();

		int error = SweetLineNative.EngineRegisterStyle(_handle, name, styleId);
		SweetLineNative.ThrowIfError(error, "register style");
	}

	/// <summary>
	/// Looks up the style name registered for <paramref name="styleId"/>.
	/// </summary>
	public string? GetStyleName(int styleId) {
		EnsureOpen();

		IntPtr ptr = SweetLineNative.EngineStyleName(_handle, styleId);
		return ptr == IntPtr.Zero ? null : Marshal.PtrToStringUTF8(ptr);
	}

	/// <summary>
	/// Compiles and registers a syntax definition from JSON text.
	/// </summary>
	/// <param name="json">Syntax rule JSON content.</param>
	/// <param name="inlineStyle">True to compile embedded <c>styles[]</c> into the syntax palette.</param>
	/// <exception cref="SyntaxCompileError">Thrown when syntax compilation fails.</exception>
	public void CompileJson(string json, bool inlineStyle = false) {
		ArgumentNullException.ThrowIfNull(json);
		EnsureOpen();

		int error = SweetLineNative.EngineCompileJson(_handle, json, inlineStyle, out SweetLineNative.SlErrorInfo errorInfo);
		SweetLineNative.ThrowIfCompileError(error, in errorInfo);
	}

	/// <summary>
	/// Compiles and registers a syntax definition from a JSON file on disk.
	/// </summary>
	/// <param name="path">File system path to the syntax JSON file.</param>
	/// <param name="inlineStyle">True to compile embedded <c>styles[]</c> into the syntax palette.</param>
	/// <exception cref="SyntaxCompileError">Thrown when syntax compilation fails.</exception>
	public void CompileFile(string path, bool inlineStyle = false) {
		ArgumentNullException.ThrowIfNull(path);
		EnsureOpen();

		int error = SweetLineNative.EngineCompileFile(_handle, path, inlineStyle, out SweetLineNative.SlErrorInfo errorInfo);
		SweetLineNative.ThrowIfCompileError(error, in errorInfo);
	}

	/// <summary>
	/// Copies the static inline style palette of a compiled syntax, or returns <see langword="null"/> if not found.
	/// </summary>
	public StylePalette? GetPalette(string syntaxName) {
		ArgumentNullException.ThrowIfNull(syntaxName);
		EnsureOpen();

		int error = SweetLineNative.EngineGetPalette(_handle, syntaxName, null, 0, out uint count, out bool hasInline);
		if (error == SweetLineNative.ErrSyntaxNotFound) {
			return null;
		}

		SweetLineNative.ThrowIfError(error, "query syntax palette");
		if (count == 0) {
			return new StylePalette([], hasInline);
		}

		SweetLineNative.SlStyle[] rawStyles = new SweetLineNative.SlStyle[count];
		error = SweetLineNative.EngineGetPalette(_handle, syntaxName, rawStyles, count, out count, out hasInline);
		SweetLineNative.ThrowIfError(error, "get syntax palette");

		Style[] styles = new Style[count];
		for (int i = 0; i < styles.Length; i++) {
			SweetLineNative.SlStyle raw = rawStyles[i];
			styles[i] = new Style(raw.Foreground, raw.Background, raw.Flags);
		}

		return new StylePalette(styles, hasInline);
	}

	/// <summary>
	/// Highlights raw text in a single call using a syntax name (checked first) or file name.
	/// </summary>
	public HighlightResult HighlightText(string syntaxOrFile, string text, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		ArgumentNullException.ThrowIfNull(syntaxOrFile);
		ArgumentNullException.ThrowIfNull(text);
		EnsureOpen();

		byte[]? utf8 = Utf8Helper.Encode(text, out nuint byteLen);
		SweetLineNative.SlLineEntry[] linesScratch = GC.AllocateArray<SweetLineNative.SlLineEntry>(64, pinned: true);
		SweetLineNative.SlToken[] tokensScratch = GC.AllocateArray<SweetLineNative.SlToken>(256, pinned: true);

		while (true) {
			SweetLineNative.SlHighlightOut outBuf = new() {
				Lines = Marshal.UnsafeAddrOfPinnedArrayElement(linesScratch, 0),
				LinesCapacity = (uint)linesScratch.Length,
				Tokens = Marshal.UnsafeAddrOfPinnedArrayElement(tokensScratch, 0),
				TokensCapacity = (uint)tokensScratch.Length
			};

			int error = SweetLineNative.EngineHighlightText(_handle, syntaxOrFile, utf8, byteLen, columnUnit, ref outBuf);
			GC.KeepAlive(linesScratch);
			GC.KeepAlive(tokensScratch);

			if (error == SweetLineNative.ErrSyntaxNotFound) {
				return HighlightResult.Empty(columnUnit);
			}

			if (error == SweetLineNative.ErrBufferTooSmall) {
				if (outBuf.LinesCount > linesScratch.Length) {
					linesScratch = GC.AllocateArray<SweetLineNative.SlLineEntry>((int)outBuf.LinesCount, pinned: true);
				}

				if (outBuf.TokensCount > tokensScratch.Length) {
					tokensScratch = GC.AllocateArray<SweetLineNative.SlToken>((int)outBuf.TokensCount, pinned: true);
				}

				continue;
			}

			SweetLineNative.ThrowIfError(error, "highlight text");
			return BufferParser.BuildHighlightResult(in outBuf, linesScratch, tokensScratch, columnUnit);
		}
	}

	/// <summary>
	/// Analyzes a single line starting from <paramref name="startState"/> without maintaining document state.
	/// </summary>
	public LineAnalyzeResult AnalyzeLine(string syntaxOrFile, string lineText, uint startState = 0,
		ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		ArgumentNullException.ThrowIfNull(syntaxOrFile);
		ArgumentNullException.ThrowIfNull(lineText);
		EnsureOpen();

		byte[]? utf8 = Utf8Helper.Encode(lineText, out nuint byteLen);
		SweetLineNative.SlToken[] tokensScratch = new SweetLineNative.SlToken[32];

		while (true) {
			int error = SweetLineNative.EngineAnalyzeLine(_handle, syntaxOrFile, utf8, byteLen, startState, columnUnit,
				tokensScratch, (uint)tokensScratch.Length, out uint tokenCount, out uint endState, out bool truncated);

			if (error == SweetLineNative.ErrSyntaxNotFound) {
				return new LineAnalyzeResult([], startState, false);
			}

			if (error == SweetLineNative.ErrBufferTooSmall) {
				tokensScratch = new SweetLineNative.SlToken[tokenCount];
				continue;
			}

			SweetLineNative.ThrowIfError(error, "analyze line");
			Token[] tokens = tokenCount == 0
				? []
				: MemoryMarshal.Cast<SweetLineNative.SlToken, Token>(tokensScratch.AsSpan(0, (int)tokenCount)).ToArray();
			return new LineAnalyzeResult(tokens, endState, truncated);
		}
	}

	/// <summary>
	/// Computes indent guides for raw text in a single call.
	/// </summary>
	public IndentGuideResult AnalyzeIndentGuides(string syntaxOrFile, string text, int tabSize = 4) {
		ArgumentNullException.ThrowIfNull(syntaxOrFile);
		ArgumentNullException.ThrowIfNull(text);
		EnsureOpen();

		byte[]? utf8 = Utf8Helper.Encode(text, out nuint byteLen);
		int[] scratch = GC.AllocateArray<int>(256, pinned: true);

		while (true) {
			SweetLineNative.SlIntBuffer outBuf = new() {
				Data = Marshal.UnsafeAddrOfPinnedArrayElement(scratch, 0),
				Capacity = (uint)scratch.Length
			};

			int error = SweetLineNative.EngineAnalyzeIndentGuides(_handle, syntaxOrFile, utf8, byteLen, tabSize, ref outBuf);
			GC.KeepAlive(scratch);

			if (error == SweetLineNative.ErrSyntaxNotFound) {
				return IndentGuideResult.Empty();
			}

			if (error == SweetLineNative.ErrBufferTooSmall) {
				scratch = GC.AllocateArray<int>((int)outBuf.Length, pinned: true);
				continue;
			}

			SweetLineNative.ThrowIfError(error, "analyze indent guides");
			return BufferParser.ParseIndentGuides(scratch.AsSpan(0, (int)outBuf.Length));
		}
	}

	/// <summary>
	/// Computes bracket pairs for raw text in a single call.
	/// </summary>
	public BracketResult AnalyzeBracketPairs(string syntaxOrFile, string text, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		ArgumentNullException.ThrowIfNull(syntaxOrFile);
		ArgumentNullException.ThrowIfNull(text);
		EnsureOpen();

		byte[]? utf8 = Utf8Helper.Encode(text, out nuint byteLen);
		int[] scratch = GC.AllocateArray<int>(256, pinned: true);

		while (true) {
			SweetLineNative.SlIntBuffer outBuf = new() {
				Data = Marshal.UnsafeAddrOfPinnedArrayElement(scratch, 0),
				Capacity = (uint)scratch.Length
			};

			int error = SweetLineNative.EngineAnalyzeBracketPairs(_handle, syntaxOrFile, utf8, byteLen, columnUnit, ref outBuf);
			GC.KeepAlive(scratch);

			if (error == SweetLineNative.ErrSyntaxNotFound) {
				return BracketResult.Empty();
			}

			if (error == SweetLineNative.ErrBufferTooSmall) {
				scratch = GC.AllocateArray<int>((int)outBuf.Length, pinned: true);
				continue;
			}

			SweetLineNative.ThrowIfError(error, "analyze bracket pairs");
			return BufferParser.ParseBracketPairs(scratch.AsSpan(0, (int)outBuf.Length));
		}
	}

	/// <summary>
	/// Creates an incremental <see cref="Analyzer"/> by routing <paramref name="fileName"/> and binding an external <see cref="ILineSource"/>.
	/// </summary>
	/// <returns>The created analyzer, or <see langword="null"/> if no compiled syntax matches <paramref name="fileName"/>.</returns>
	public Analyzer? CreateAnalyzer(string fileName, ILineSource source, AnalyzerConfig? config = null) {
		ArgumentNullException.ThrowIfNull(fileName);
		ArgumentNullException.ThrowIfNull(source);
		EnsureOpen();

		LineSourceBridge bridge = new(source);
		SweetLineNative.SlLineSource nativeSource = bridge.ToNative();
		IntPtr analyzerHandle;
		if (config.HasValue) {
			SweetLineNative.SlAnalyzerConfig nativeConfig = config.Value.ToNative();
			analyzerHandle = SweetLineNative.AnalyzerCreate(_handle, fileName, in nativeSource, in nativeConfig);
		} else {
			analyzerHandle = SweetLineNative.AnalyzerCreate(_handle, fileName, in nativeSource, IntPtr.Zero);
		}

		if (analyzerHandle == IntPtr.Zero) {
			bridge.Dispose();
			return null;
		}

		return new Analyzer(analyzerHandle, bridge);
	}

	/// <summary>
	/// Creates an incremental <see cref="Analyzer"/> using an explicit syntax name and an external <see cref="ILineSource"/>.
	/// </summary>
	/// <returns>The created analyzer, or <see langword="null"/> if <paramref name="syntaxName"/> is not compiled.</returns>
	public Analyzer? CreateAnalyzerBySyntax(string syntaxName, ILineSource source, AnalyzerConfig? config = null) {
		ArgumentNullException.ThrowIfNull(syntaxName);
		ArgumentNullException.ThrowIfNull(source);
		EnsureOpen();

		LineSourceBridge bridge = new(source);
		SweetLineNative.SlLineSource nativeSource = bridge.ToNative();
		IntPtr analyzerHandle;
		if (config.HasValue) {
			SweetLineNative.SlAnalyzerConfig nativeConfig = config.Value.ToNative();
			analyzerHandle = SweetLineNative.AnalyzerCreateBySyntax(_handle, syntaxName, in nativeSource, in nativeConfig);
		} else {
			analyzerHandle = SweetLineNative.AnalyzerCreateBySyntax(_handle, syntaxName, in nativeSource, IntPtr.Zero);
		}

		if (analyzerHandle == IntPtr.Zero) {
			bridge.Dispose();
			return null;
		}

		return new Analyzer(analyzerHandle, bridge);
	}

	/// <summary>
	/// Creates a <see cref="DocumentAnalyzer"/> bound directly to a built-in <see cref="Document"/>.
	/// </summary>
	/// <param name="document">Managed built-in document.</param>
	/// <param name="syntaxOrFile">Optional explicit syntax name or file name; when <see langword="null"/>, routes by <see cref="Document.Uri"/>.</param>
	/// <param name="config">Optional analyzer configuration.</param>
	/// <returns>The created document analyzer, or <see langword="null"/> if no syntax matches.</returns>
	public DocumentAnalyzer? CreateDocumentAnalyzer(Document document, string? syntaxOrFile = null, AnalyzerConfig? config = null) {
		ArgumentNullException.ThrowIfNull(document);
		EnsureOpen();

		IntPtr docHandle = document.GetHandleOrThrow();
		IntPtr analyzerHandle;
		if (config.HasValue) {
			SweetLineNative.SlAnalyzerConfig nativeConfig = config.Value.ToNative();
			analyzerHandle = SweetLineNative.AnalyzerCreateForDocument(_handle, syntaxOrFile, docHandle, in nativeConfig);
		} else {
			analyzerHandle = SweetLineNative.AnalyzerCreateForDocument(_handle, syntaxOrFile, docHandle, IntPtr.Zero);
		}

		if (analyzerHandle == IntPtr.Zero) {
			return null;
		}

		return new DocumentAnalyzer(document, new Analyzer(analyzerHandle, null));
	}

	/// <summary>
	/// Closes and releases the native engine handle.
	/// </summary>
	public void Close() => Dispose();

	/// <summary>
	/// Releases native resources associated with this engine.
	/// </summary>
	public void Dispose() {
		Dispose(true);
		GC.SuppressFinalize(this);
	}

	private void Dispose(bool disposing) {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		IntPtr handle = Interlocked.Exchange(ref _handle, IntPtr.Zero);
		if (handle != IntPtr.Zero) {
			try {
				SweetLineNative.EngineDestroy(handle);
			} catch when (!disposing) {
			}
		}
	}

	private void EnsureOpen() {
		if (Volatile.Read(ref _disposed) != 0 || _handle == IntPtr.Zero) {
			throw new ObjectDisposedException(nameof(Engine));
		}
	}
}

/// <summary>
/// Incremental document analyzer bound to a compiled syntax and a line source.
/// </summary>
public sealed class Analyzer : IDisposable {
	private IntPtr _handle;
	private LineSourceBridge? _lineSourceBridge;
	private int _disposed;

	private SweetLineNative.SlLineEntry[]? _lineScratch;
	private IntPtr _lineScratchPtr;
	private SweetLineNative.SlToken[]? _tokenScratch;
	private IntPtr _tokenScratchPtr;
	private int[]? _intScratch;
	private IntPtr _intScratchPtr;

	internal Analyzer(IntPtr handle, LineSourceBridge? lineSourceBridge) {
		_handle = handle;
		_lineSourceBridge = lineSourceBridge;
	}

	~Analyzer() {
		Dispose(false);
	}

	/// <summary>
	/// Gets the current exact lexical state frontier (exclusive line index).
	/// </summary>
	public uint HighlightFrontier {
		get {
			EnsureOpen();
			return SweetLineNative.AnalyzerHighlightFrontier(_handle);
		}
	}

	/// <summary>
	/// Gets the current structural Dyck B-Tree frontier (exclusive line index).
	/// </summary>
	public uint StructureFrontier {
		get {
			EnsureOpen();
			return SweetLineNative.AnalyzerStructureFrontier(_handle);
		}
	}

	/// <summary>
	/// Applies a single line-topology edit after the host has mutated its line source.
	/// </summary>
	public EditResult ApplyEdit(LineEdit edit, Budget? localBudget = null) {
		return ApplyEdits([edit], localBudget);
	}

	/// <summary>
	/// Applies a batch of line-topology edits after the host has mutated its line source.
	/// </summary>
	public EditResult ApplyEdits(IReadOnlyList<LineEdit> edits, Budget? localBudget = null) {
		ArgumentNullException.ThrowIfNull(edits);
		EnsureOpen();

		SweetLineNative.SlLineEdit[]? nativeEdits = null;
		if (edits.Count > 0) {
			nativeEdits = new SweetLineNative.SlLineEdit[edits.Count];
			for (int i = 0; i < edits.Count; i++) {
				LineEdit edit = edits[i];
				nativeEdits[i] = new SweetLineNative.SlLineEdit {
					StartLine = edit.StartLine,
					OldEndLine = edit.OldEndLine,
					NewEndLine = edit.NewEndLine
				};
			}
		}

		int error;
		SweetLineNative.SlEditResult result;
		if (localBudget.HasValue) {
			SweetLineNative.SlBudget nativeBudget = localBudget.Value.ToNative();
			error = SweetLineNative.AnalyzerApplyEdits(_handle, nativeEdits, (nuint)edits.Count, in nativeBudget, out result);
			GC.KeepAlive(localBudget.Value.CancelToken);
		} else {
			error = SweetLineNative.AnalyzerApplyEdits(_handle, nativeEdits, (nuint)edits.Count, IntPtr.Zero, out result);
		}

		SweetLineNative.ThrowIfError(error, "apply analyzer edits");
		return new EditResult(result.Converged, result.DirtyStartLine, result.DirtyLineCount, result.ExactFrontierLine);
	}

	/// <summary>
	/// Incrementally advances the exact lexical frontier through <paramref name="targetLine"/> (inclusive).
	/// </summary>
	public AdvanceResult AdvanceHighlight(uint targetLine, Budget? budget = null) {
		EnsureOpen();

		int error;
		SweetLineNative.SlAdvanceResult result;
		if (budget.HasValue) {
			SweetLineNative.SlBudget nativeBudget = budget.Value.ToNative();
			error = SweetLineNative.AnalyzerAdvanceHighlight(_handle, targetLine, in nativeBudget, out result);
			GC.KeepAlive(budget.Value.CancelToken);
		} else {
			error = SweetLineNative.AnalyzerAdvanceHighlight(_handle, targetLine, IntPtr.Zero, out result);
		}

		SweetLineNative.ThrowIfError(error, "advance highlight");
		return ToAdvanceResult(in result);
	}

	/// <summary>
	/// Incrementally advances the structural Dyck B-Tree through <paramref name="targetLine"/> (inclusive).
	/// </summary>
	public AdvanceResult AdvanceStructure(uint targetLine, Budget? budget = null) {
		EnsureOpen();

		int error;
		SweetLineNative.SlAdvanceResult result;
		if (budget.HasValue) {
			SweetLineNative.SlBudget nativeBudget = budget.Value.ToNative();
			error = SweetLineNative.AnalyzerAdvanceStructure(_handle, targetLine, in nativeBudget, out result);
			GC.KeepAlive(budget.Value.CancelToken);
		} else {
			error = SweetLineNative.AnalyzerAdvanceStructure(_handle, targetLine, IntPtr.Zero, out result);
		}

		SweetLineNative.ThrowIfError(error, "advance structure");
		return ToAdvanceResult(in result);
	}

	/// <summary>
	/// Queries highlight tokens for <c>[startLine, startLine + lineCount)</c>.
	/// </summary>
	public HighlightResult QueryHighlight(uint startLine, uint lineCount, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		HighlightMode mode = HighlightMode.Approximate, Budget? budget = null) {
		EnsureOpen();
		int initialLines = (int)Math.Clamp(lineCount, 64u, 1024u);
		EnsureHighlightScratch(initialLines, 256);

		SweetLineNative.SlHighlightOptions options = new() {
			ColumnUnit = columnUnit,
			Mode = mode,
			Budget = budget.HasValue ? budget.Value.ToNative() : default
		};

		while (true) {
			SweetLineNative.SlHighlightOut outBuf = new() {
				Lines = _lineScratchPtr,
				LinesCapacity = (uint)_lineScratch!.Length,
				Tokens = _tokenScratchPtr,
				TokensCapacity = (uint)_tokenScratch!.Length
			};

			int error = SweetLineNative.AnalyzerQueryHighlight(_handle, startLine, lineCount, in options, ref outBuf);
			GC.KeepAlive(budget?.CancelToken);
			GC.KeepAlive(_lineScratch);
			GC.KeepAlive(_tokenScratch);

			if (error == SweetLineNative.ErrBufferTooSmall) {
				EnsureHighlightScratch((int)outBuf.LinesCount, (int)outBuf.TokensCount);
				continue;
			}

			SweetLineNative.ThrowIfError(error, "query highlight");
			return BufferParser.BuildHighlightResult(in outBuf, _lineScratch, _tokenScratch, columnUnit);
		}
	}

	/// <summary>
	/// Queries indent guides for <c>[startLine, startLine + lineCount)</c>.
	/// </summary>
	public IndentGuideResult QueryIndentGuides(uint startLine, uint lineCount, Budget? budget = null) {
		EnsureOpen();
		EnsureIntScratch(256);

		while (true) {
			SweetLineNative.SlIntBuffer outBuf = new() {
				Data = _intScratchPtr,
				Capacity = (uint)_intScratch!.Length
			};

			int error;
			if (budget.HasValue) {
				SweetLineNative.SlBudget nativeBudget = budget.Value.ToNative();
				error = SweetLineNative.AnalyzerQueryIndentGuides(_handle, startLine, lineCount, in nativeBudget, ref outBuf);
				GC.KeepAlive(budget.Value.CancelToken);
			} else {
				error = SweetLineNative.AnalyzerQueryIndentGuides(_handle, startLine, lineCount, IntPtr.Zero, ref outBuf);
			}

			GC.KeepAlive(_intScratch);

			if (error == SweetLineNative.ErrBufferTooSmall) {
				EnsureIntScratch((int)outBuf.Length);
				continue;
			}

			SweetLineNative.ThrowIfError(error, "query indent guides");
			return BufferParser.ParseIndentGuides(_intScratch.AsSpan(0, (int)outBuf.Length));
		}
	}

	/// <summary>
	/// Queries bracket pairs for <c>[startLine, startLine + lineCount)</c>.
	/// </summary>
	public BracketResult QueryBracketPairs(uint startLine, uint lineCount, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		Budget? budget = null) {
		EnsureOpen();
		EnsureIntScratch(256);

		while (true) {
			SweetLineNative.SlIntBuffer outBuf = new() {
				Data = _intScratchPtr,
				Capacity = (uint)_intScratch!.Length
			};

			int error;
			if (budget.HasValue) {
				SweetLineNative.SlBudget nativeBudget = budget.Value.ToNative();
				error = SweetLineNative.AnalyzerQueryBracketPairs(_handle, startLine, lineCount, columnUnit, in nativeBudget, ref outBuf);
				GC.KeepAlive(budget.Value.CancelToken);
			} else {
				error = SweetLineNative.AnalyzerQueryBracketPairs(_handle, startLine, lineCount, columnUnit, IntPtr.Zero, ref outBuf);
			}

			GC.KeepAlive(_intScratch);

			if (error == SweetLineNative.ErrBufferTooSmall) {
				EnsureIntScratch((int)outBuf.Length);
				continue;
			}

			SweetLineNative.ThrowIfError(error, "query bracket pairs");
			return BufferParser.ParseBracketPairs(_intScratch.AsSpan(0, (int)outBuf.Length));
		}
	}

	/// <summary>
	/// Finds the matching partner bracket at <c>(line, column)</c>, or returns <see langword="null"/> if none matches.
	/// </summary>
	public BracketMatch? FindMatchingBracket(uint line, uint column, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		Budget? budget = null) {
		EnsureOpen();

		bool matched;
		SweetLineNative.SlBracketMatch nativeMatch;
		if (budget.HasValue) {
			SweetLineNative.SlBudget nativeBudget = budget.Value.ToNative();
			matched = SweetLineNative.AnalyzerFindMatchingBracket(_handle, line, column, columnUnit, in nativeBudget, out nativeMatch);
			GC.KeepAlive(budget.Value.CancelToken);
		} else {
			matched = SweetLineNative.AnalyzerFindMatchingBracket(_handle, line, column, columnUnit, IntPtr.Zero, out nativeMatch);
		}

		if (!matched) {
			return null;
		}

		TextRange self = new(
			new Position(nativeMatch.SelfLine, nativeMatch.SelfCol),
			new Position(nativeMatch.SelfLine, nativeMatch.SelfCol + nativeMatch.SelfLen));
		TextRange partner = new(
			new Position(nativeMatch.PartnerLine, nativeMatch.PartnerCol),
			new Position(nativeMatch.PartnerLine, nativeMatch.PartnerCol + nativeMatch.PartnerLen));
		return new BracketMatch(self, partner);
	}

	/// <summary>
	/// Closes and releases the native analyzer handle.
	/// </summary>
	public void Close() => Dispose();

	/// <summary>
	/// Releases native resources associated with this analyzer.
	/// </summary>
	public void Dispose() {
		Dispose(true);
		GC.SuppressFinalize(this);
	}

	private void EnsureHighlightScratch(int requiredLines, int requiredTokens) {
		if (_lineScratch is null || _lineScratch.Length < requiredLines) {
			int capacity = GrowCapacity(_lineScratch?.Length ?? 0, Math.Max(requiredLines, 64));
			_lineScratch = GC.AllocateArray<SweetLineNative.SlLineEntry>(capacity, pinned: true);
			_lineScratchPtr = Marshal.UnsafeAddrOfPinnedArrayElement(_lineScratch, 0);
		}

		if (_tokenScratch is null || _tokenScratch.Length < requiredTokens) {
			int capacity = GrowCapacity(_tokenScratch?.Length ?? 0, Math.Max(requiredTokens, 256));
			_tokenScratch = GC.AllocateArray<SweetLineNative.SlToken>(capacity, pinned: true);
			_tokenScratchPtr = Marshal.UnsafeAddrOfPinnedArrayElement(_tokenScratch, 0);
		}
	}

	private void EnsureIntScratch(int requiredLength) {
		if (_intScratch is null || _intScratch.Length < requiredLength) {
			int capacity = GrowCapacity(_intScratch?.Length ?? 0, Math.Max(requiredLength, 256));
			_intScratch = GC.AllocateArray<int>(capacity, pinned: true);
			_intScratchPtr = Marshal.UnsafeAddrOfPinnedArrayElement(_intScratch, 0);
		}
	}

	private static int GrowCapacity(int current, int required) {
		int doubled = current > 0 && current <= int.MaxValue / 2 ? current * 2 : required;
		return Math.Max(required, doubled);
	}

	private static AdvanceResult ToAdvanceResult(in SweetLineNative.SlAdvanceResult result) {
		return new AdvanceResult(
			result.Status,
			result.ExactFrontierLine,
			result.ProcessedLines,
			result.HasStateChange,
			result.ChangedStartLine,
			result.ChangedLineCount);
	}

	private void Dispose(bool disposing) {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		IntPtr handle = Interlocked.Exchange(ref _handle, IntPtr.Zero);
		if (handle != IntPtr.Zero) {
			try {
				SweetLineNative.AnalyzerDestroy(handle);
			} catch when (!disposing) {
			}
		}

		LineSourceBridge? bridge = Interlocked.Exchange(ref _lineSourceBridge, null);
		bridge?.Dispose();
		_lineScratch = null;
		_tokenScratch = null;
		_intScratch = null;
	}

	private void EnsureOpen() {
		if (Volatile.Read(ref _disposed) != 0 || _handle == IntPtr.Zero) {
			throw new ObjectDisposedException(nameof(Analyzer));
		}
	}
}

/// <summary>
/// High-level facade combining a built-in <see cref="Document"/> with an incremental <see cref="Analyzer"/>.
/// Defaults column coordinates to <see cref="ColumnUnit.Utf16CodeUnits"/> to match .NET <see cref="string"/> indexing.
/// </summary>
public sealed class DocumentAnalyzer : IDisposable {
	private int _disposed;

	/// <summary>Underlying built-in document.</summary>
	public Document Document { get; }

	/// <summary>Underlying incremental core analyzer.</summary>
	public Analyzer Core { get; }

	internal DocumentAnalyzer(Document document, Analyzer core) {
		Document = document;
		Core = core;
	}

	/// <summary>
	/// Highlights the entire document synchronously in exact mode.
	/// </summary>
	public HighlightResult Analyze(ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		EnsureOpen();
		return Core.QueryHighlight(0, Document.LineCount, columnUnit, HighlightMode.Exact);
	}

	/// <summary>
	/// Highlights a specific line range of the document.
	/// </summary>
	public HighlightResult AnalyzeRange(LineRange range, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		HighlightMode mode = HighlightMode.Exact, Budget? budget = null) {
		EnsureOpen();
		return Core.QueryHighlight(range.StartLine, range.LineCount, columnUnit, mode, budget);
	}

	/// <summary>
	/// Patches the underlying document and returns the updated full-document highlight.
	/// </summary>
	public HighlightResult PatchAndAnalyze(TextRange range, string newText, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		EnsureOpen();
		LineEdit edit = Document.Patch(range, newText, columnUnit);
		Core.ApplyEdit(edit, Budget.Unlimited);
		return Analyze(columnUnit);
	}

	/// <summary>
	/// Patches the underlying document and returns the updated highlight for <paramref name="visibleRange"/>.
	/// </summary>
	public HighlightResult PatchAndAnalyzeRange(TextRange range, string newText, LineRange visibleRange,
		ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits, HighlightMode mode = HighlightMode.Exact, Budget? budget = null) {
		EnsureOpen();
		LineEdit edit = Document.Patch(range, newText, columnUnit);
		Core.ApplyEdit(edit, Budget.Unlimited);
		return AnalyzeRange(visibleRange, columnUnit, mode, budget);
	}

	/// <summary>
	/// Computes indent guides for the entire document.
	/// </summary>
	public IndentGuideResult AnalyzeIndentGuides() {
		EnsureOpen();
		return Core.QueryIndentGuides(0, Document.LineCount);
	}

	/// <summary>
	/// Computes indent guides for a specific line range.
	/// </summary>
	public IndentGuideResult AnalyzeIndentGuides(LineRange range, Budget? budget = null) {
		EnsureOpen();
		return Core.QueryIndentGuides(range.StartLine, range.LineCount, budget);
	}

	/// <summary>
	/// Computes bracket pairs for the entire document.
	/// </summary>
	public BracketResult AnalyzeBracketPairs(ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		EnsureOpen();
		return Core.QueryBracketPairs(0, Document.LineCount, columnUnit);
	}

	/// <summary>
	/// Computes bracket pairs for a specific line range.
	/// </summary>
	public BracketResult AnalyzeBracketPairs(LineRange range, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		Budget? budget = null) {
		EnsureOpen();
		return Core.QueryBracketPairs(range.StartLine, range.LineCount, columnUnit, budget);
	}

	/// <summary>
	/// Finds the matching partner bracket at <c>(line, column)</c>.
	/// </summary>
	public BracketMatch? FindMatchingBracket(uint line, uint column, ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits,
		Budget? budget = null) {
		EnsureOpen();
		return Core.FindMatchingBracket(line, column, columnUnit, budget);
	}

	/// <summary>
	/// Closes and releases the underlying analyzer (does not dispose <see cref="Document"/>).
	/// </summary>
	public void Close() => Dispose();

	/// <summary>
	/// Releases native resources owned by <see cref="Core"/> (does not dispose <see cref="Document"/>).
	/// </summary>
	public void Dispose() {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		Core.Dispose();
	}

	private void EnsureOpen() {
		if (Volatile.Read(ref _disposed) != 0) {
			throw new ObjectDisposedException(nameof(DocumentAnalyzer));
		}
	}
}

/// <summary>
/// Native callback bridge adapting <see cref="ILineSource"/> to <c>sl_line_source_t</c>.
/// </summary>
internal sealed class LineSourceBridge : IDisposable {
	private static readonly SweetLineNative.SlLineCountCallback s_lineCountCallback = HandleLineCount;
	private static readonly SweetLineNative.SlReadLineCallback s_readLineCallback = HandleReadLine;
	private static readonly IntPtr s_lineCountPtr = Marshal.GetFunctionPointerForDelegate(s_lineCountCallback);
	private static readonly IntPtr s_readLinePtr = Marshal.GetFunctionPointerForDelegate(s_readLineCallback);

	private readonly ILineSource _source;
	private GCHandle _selfHandle;
	private byte[] _utf8Buffer;
	private IntPtr _utf8BufferPtr;
	private int _disposed;

	internal LineSourceBridge(ILineSource source) {
		_source = source;
		_utf8Buffer = GC.AllocateArray<byte>(256, pinned: true);
		_utf8BufferPtr = Marshal.UnsafeAddrOfPinnedArrayElement(_utf8Buffer, 0);
		_selfHandle = GCHandle.Alloc(this);
	}

	internal SweetLineNative.SlLineSource ToNative() {
		return new SweetLineNative.SlLineSource {
			UserData = GCHandle.ToIntPtr(_selfHandle),
			LineCount = s_lineCountPtr,
			ReadLine = s_readLinePtr
		};
	}

	public void Dispose() {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		if (_selfHandle.IsAllocated) {
			_selfHandle.Free();
		}

		_utf8Buffer = [];
		_utf8BufferPtr = IntPtr.Zero;
	}

	private bool ReadLineCore(uint line, out IntPtr outPtr, out nuint outLen) {
		string? text = _source.ReadLine(line);
		if (text is null) {
			outPtr = IntPtr.Zero;
			outLen = 0;
			return false;
		}

		if (text.Length == 0) {
			outPtr = IntPtr.Zero;
			outLen = 0;
			return true;
		}

		int byteCount = Encoding.UTF8.GetByteCount(text);
		if (byteCount > _utf8Buffer.Length) {
			int newCapacity = Math.Max(byteCount, _utf8Buffer.Length <= int.MaxValue / 2 ? _utf8Buffer.Length * 2 : byteCount);
			_utf8Buffer = GC.AllocateArray<byte>(newCapacity, pinned: true);
			_utf8BufferPtr = Marshal.UnsafeAddrOfPinnedArrayElement(_utf8Buffer, 0);
		}

		Encoding.UTF8.GetBytes(text, 0, text.Length, _utf8Buffer, 0);
		outPtr = _utf8BufferPtr;
		outLen = (nuint)byteCount;
		return true;
	}

	private static uint HandleLineCount(IntPtr userData) {
		if (userData == IntPtr.Zero) {
			return 0;
		}

		try {
			GCHandle handle = GCHandle.FromIntPtr(userData);
			return handle.Target is LineSourceBridge bridge ? bridge._source.LineCount : 0;
		} catch {
			return 0;
		}
	}

	private static bool HandleReadLine(IntPtr userData, uint line, out IntPtr outPtr, out nuint outLen) {
		outPtr = IntPtr.Zero;
		outLen = 0;
		if (userData == IntPtr.Zero) {
			return false;
		}

		try {
			GCHandle handle = GCHandle.FromIntPtr(userData);
			if (handle.Target is not LineSourceBridge bridge) {
				return false;
			}

			return bridge.ReadLineCore(line, out outPtr, out outLen);
		} catch {
			outPtr = IntPtr.Zero;
			outLen = 0;
			return false;
		}
	}
}

internal static class Utf8Helper {
	internal static byte[]? Encode(string text, out nuint length) {
		if (text.Length == 0) {
			length = 0;
			return null;
		}

		byte[] bytes = Encoding.UTF8.GetBytes(text);
		length = (nuint)bytes.Length;
		return bytes;
	}
}

internal static class BufferParser {
	internal static HighlightResult BuildHighlightResult(in SweetLineNative.SlHighlightOut outBuf,
		SweetLineNative.SlLineEntry[] lineScratch, SweetLineNative.SlToken[] tokenScratch, ColumnUnit columnUnit) {
		int lineCount = (int)outBuf.LinesCount;
		int tokenCount = (int)outBuf.TokensCount;

		LineEntry[] lines = lineCount == 0 ? [] : new LineEntry[lineCount];
		for (int i = 0; i < lineCount; i++) {
			SweetLineNative.SlLineEntry raw = lineScratch[i];
			lines[i] = new LineEntry(raw.TokenOffset, raw.TokenCount, raw.EndState, raw.Flags);
		}

		Token[] tokens = tokenCount == 0
			? []
			: MemoryMarshal.Cast<SweetLineNative.SlToken, Token>(tokenScratch.AsSpan(0, tokenCount)).ToArray();

		return new HighlightResult(
			outBuf.StartLine,
			outBuf.TotalLineCount,
			outBuf.ExactFrontierLine,
			columnUnit,
			outBuf.Status,
			outBuf.IsApproximate,
			lines,
			tokens);
	}

	internal static IndentGuideResult ParseIndentGuides(ReadOnlySpan<int> data) {
		if (data.Length < 4) {
			return IndentGuideResult.Empty();
		}

		int guideCount = Math.Max(data[0], 0);
		int lineStateCount = Math.Max(data[1], 0);
		uint startLine = (uint)Math.Max(data[2], 0);
		uint totalLineCount = (uint)Math.Max(data[3], 0);

		int offset = 4;
		IndentGuideLine[] guides = guideCount == 0 ? [] : new IndentGuideLine[guideCount];
		for (int i = 0; i < guideCount; i++) {
			if (offset + 8 > data.Length) {
				guides = guides[..i];
				break;
			}

			int column = data[offset++];
			int guideStartLine = data[offset++];
			int guideEndLine = data[offset++];
			int nestingLevel = data[offset++];
			int scopeRuleId = data[offset++];
			bool continuesBefore = data[offset++] != 0;
			bool continuesAfter = data[offset++] != 0;
			int branchCount = Math.Max(data[offset++], 0);

			BranchPoint[] branches = branchCount == 0 ? [] : new BranchPoint[branchCount];
			for (int b = 0; b < branchCount; b++) {
				if (offset + 2 > data.Length) {
					branches = branches[..b];
					break;
				}

				int branchLine = data[offset++];
				int branchColumn = data[offset++];
				branches[b] = new BranchPoint(branchLine, branchColumn);
			}

			guides[i] = new IndentGuideLine(column, guideStartLine, guideEndLine, nestingLevel, scopeRuleId,
				continuesBefore, continuesAfter, branches);
		}

		LineScopeState[] lineStates = lineStateCount == 0 ? [] : new LineScopeState[lineStateCount];
		for (int i = 0; i < lineStateCount; i++) {
			if (offset + 4 > data.Length) {
				lineStates = lineStates[..i];
				break;
			}

			int nestingLevel = data[offset++];
			ScopeState scopeState = (ScopeState)data[offset++];
			int scopeColumn = data[offset++];
			int indentLevel = data[offset++];
			lineStates[i] = new LineScopeState(nestingLevel, scopeState, scopeColumn, indentLevel);
		}

		return new IndentGuideResult(startLine, totalLineCount, guides, lineStates);
	}

	internal static BracketResult ParseBracketPairs(ReadOnlySpan<int> data) {
		if (data.Length < 4) {
			return BracketResult.Empty();
		}

		uint startLine = (uint)Math.Max(data[0], 0);
		uint totalLineCount = (uint)Math.Max(data[1], 0);
		int visibleLineCount = Math.Max(data[2], 0);
		int tokenStride = data[3];
		if (tokenStride < 8 || visibleLineCount == 0) {
			return new BracketResult(startLine, totalLineCount, []);
		}

		int offset = 4;
		LineBrackets[] lines = new LineBrackets[visibleLineCount];
		for (int i = 0; i < visibleLineCount; i++) {
			if (offset >= data.Length) {
				lines[i] = new LineBrackets();
				continue;
			}

			uint line = startLine + (uint)i;
			int tokenCount = Math.Max(data[offset++], 0);
			BracketToken[] tokens = tokenCount == 0 ? [] : new BracketToken[tokenCount];
			for (int t = 0; t < tokenCount; t++) {
				if (offset + tokenStride > data.Length) {
					tokens = tokens[..t];
					break;
				}

				int startCol = data[offset];
				int endCol = data[offset + 1];
				int depth = data[offset + 2];
				BracketKind kind = (BracketKind)data[offset + 3];
				BracketMatchState state = (BracketMatchState)data[offset + 4];
				int partnerLine = data[offset + 5];
				int partnerStartCol = data[offset + 6];
				int partnerEndCol = data[offset + 7];
				offset += tokenStride;

				TextRange range = new(new Position(line, (uint)Math.Max(startCol, 0)),
					new Position(line, (uint)Math.Max(endCol, 0)));
				TextRange? partnerRange = state == BracketMatchState.Matched && partnerLine >= 0 && partnerStartCol >= 0 && partnerEndCol >= 0
					? new TextRange(new Position((uint)partnerLine, (uint)partnerStartCol), new Position((uint)partnerLine, (uint)partnerEndCol))
					: null;
				tokens[t] = new BracketToken(range, partnerRange, depth, kind, state);
			}

			lines[i] = new LineBrackets(tokens);
		}

		return new BracketResult(startLine, totalLineCount, lines);
	}
}
