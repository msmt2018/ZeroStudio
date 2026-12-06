# Android Resource / XML Audit

This audit is the resource-analysis layer of the broader ZeroStudio dependency
audit. It is intentionally separate from Maven/Gradle SDK usage analysis.

## What it scans

- Android resource roots in all discovered modules and source sets (src/**/res).
- values resources, including strings, arrays, plurals, styles, attrs, colors,
  dimensions, integers and booleans.
- Static references in Kotlin, Java, XML, Gradle, manifests and common text
  configuration files: @type/name, ?attr/name, and R.type.name.
- Duplicate resource definitions with the same type/name/qualifier.
- Duplicate normalized string values (review candidates, not deletion targets).
- Resource files with identical SHA-256 content.
- XML parse errors across resource XML, manifests, layouts, menus and other scanned XML files.
- Repeated named XML sibling nodes, reported separately from duplicate Android resource names.
- Asset files and conservative literal-path usage candidates.
- Debug and release APK ZIP inventories: DEX, native libraries, compiled resource XML,
  assets, manifest and resources.arsc payload sizes, kept separate by APK path.

## Safety model

unused-resource-candidates.csv means no static reference was found in the
scanned repository. It does **not** prove that a resource is dead: reflection,
Resources.getIdentifier, generated names, plugin/runtime loading, external
consumers and resources in separately fetched projects may use it.

If dynamic resource/reflection lookup is found, the tool suppresses proposed
string deletions. Otherwise cleanup.patch contains a review-only unified diff
for statically unreferenced <string> elements. The tool never modifies source
files and never applies the patch. Duplicate string values are not removed
automatically because identical copy can be intentional and localization,
accessibility, plurals and formatting semantics matter.

APK inventory is based on ZIP entries. The workflow additionally runs AAPT2
to export the compiled resource table and decoded binary Manifest XML tree.
The ZIP inventory itself reports resources.arsc and binary XML payload sizes. AAPT2
resource-table decoding, DEX-to-artifact attribution, split APK/AAB analysis
and shrinker-aware reachability are follow-up stages.

## Run locally

    python scripts/dependency-audit/resource_audit.py --root . --out build/dependency-audit/resources

To include one or more built APKs (repeat --apk for each variant):

    python scripts/dependency-audit/resource_audit.py --root . --apk path/to/debug.apk --apk path/to/release.apk --out build/dependency-audit/resources

## Reports

- summary.md
- audit.json
- resource-definitions.csv
- duplicate-resource-names.csv
- duplicate-string-values.csv
- unused-resource-candidates.csv
- duplicate-files.csv
- xml-parse-errors.csv
- duplicate-xml-nodes.csv
- unused-asset-candidates.csv
- apk-inventory.csv (when an APK is supplied)
- cleanup.patch

Run it from Actions → Android Resource & APK Audit → Run workflow.
The workflow is manual-only and uploads reports as a 30-day artifact. An optional
commit_report input can also commit the generated CSV, summary, audit JSON and
cleanup.patch under docs/dependency-audit/generated on the selected non-main
branch. It never commits reports to main and never applies cleanup automatically.
