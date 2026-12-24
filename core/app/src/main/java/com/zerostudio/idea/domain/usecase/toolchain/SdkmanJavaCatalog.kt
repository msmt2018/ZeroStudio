/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

data class SdkmanJavaRelease(
  val version: String,
  val vendor: String,
  val vendorCode: String,
  val recommended: Boolean = false
) {
  val identifier: String get() = "$version-$vendorCode"
}

data class SdkmanJavaVendor(
  val name: String,
  val code: String,
  val recommended: Boolean,
  val releases: List<SdkmanJavaRelease>
)

/**
 * Pinned SDKMAN! candidate identifiers supplied by the ZeroStudio onboarding
 * catalog. UI ordering is deterministic and does not depend on network output.
 */
object SdkmanJavaCatalog {
  const val DEFAULT_IDENTIFIER = "21.0.13.1+2-zulu"
  const val DEFAULT_MAJOR_VERSION = "21"

  fun majorVersion(identifier: String?): String? {
    if (identifier == null || !contains(identifier)) return null
    return identifier.substringBefore('.').takeIf { it.toIntOrNull() != null }
  }

  private fun vendor(
    name: String,
    code: String,
    recommended: Boolean = false,
    versions: String
  ): SdkmanJavaVendor {
    val releases = versions.trimIndent().lines()
      .map(String::trim)
      .filter(String::isNotEmpty)
      .map { SdkmanJavaRelease(it, name, code, recommended) }
    return SdkmanJavaVendor(name, code, recommended, releases)
  }

  val vendors: List<SdkmanJavaVendor> = listOf(
    vendor("Zulu", "zulu", recommended = true, versions = """
      27.0.1.1+4
      27.0.1.1.1-crac+1
      27.0.1.0-fx+3.1
      26.0.2.1+1
      26.0.2.0-fx
      26.0.1.0-crac
      25.0.5.1+2
      25.0.5.1.1-crac+1
      25.0.5.0-fx+3.1
      21.0.13.1+2
      21.0.13.1.1-crac+1
      21.0.13.0-fx+3.1
      17.0.21.1+2
      17.0.21.1.1-crac+1
      17.0.21.0-fx+3.1
      11.0.33.1+1
      11.0.33.0-fx+10
      8.0.514.0+1
      8.0.512.0-fx+9
    """),
    vendor("Corretto", "amzn", versions = """
      27.0.1.1.4
      26.0.2.0+11.1
      25.0.5.1.2
      21.0.13.1.2
      17.0.21.1.2
      11.0.33.1.1
      8.514.1.1
      8.0.512.0+8.1
    """),
    vendor("GraalVM CE", "graalce", versions = """
      25.6.5.1
      24.0.1.0
      23.0.2.0
      22.0.2.0
      21.0.2.0
      17.0.9
    """),
    vendor("GraalVM Oracle", "graal", versions = """
      25.6.5.1
      25.0.5.1
      24.0.0.0
      23.0.0.0
      22.0.2.0
      21.0.0.0
      17.0.12
    """),
    vendor("Huawei", "bisheng", versions = """
      25.0.5.0+16
      21.0.13.0+16
      17.0.21.0+16
      11.0.33.0+12
    """),
    vendor("Java.net", "open", versions = """
      29.0.0.0+ea.3
      28.0.0.0+ea.29
      27.0.1.1
      26.0.0.0+35
      25.0.2.0+10
      24.0.2.0+12
      23.0.0.0+37
      22.0.1.0+8
      21.0.0.0+35
    """),
    vendor("JetBrains", "jbr", versions = """
      25.0.5.1+635117
      21.0.13.1+1163136
      17.0.14
      11.0.14.1
    """),
    vendor("Liberica", "librca", versions = """
      27.0.1.1+5
      27.0.1.1-fx+5
      26.0.2.1+1
      26.0.2.1-fx+1
      25.0.5.1+5
      25.0.5.1-fx+5
      21.0.13.1+5
      21.0.13.1-crac+6
      21.0.13.1-fx+5
      17.0.21.1+5
      17.0.21.1-fx+5
      17.0.21.1-crac+6
      11.0.33.1+5
      11.0.33.1-fx+5
      8.0.514.0+5
    """),
    vendor("Liberica NIK", "nik", versions = """
      25.0.5.1+1
      25.0.4.r25
      24.0.1.0+1
      23.1.13.1+1
      23.0.14.1+1
    """),
    vendor("Mandrel", "mandrel", versions = """
      25.0.4.1
      25.0.2.r25
      24.1.0.0
      23.1.0.0
    """),
    vendor("Microsoft", "ms", versions = """
      25.0.5.1+1
      21.0.13.1+1
      17.0.21.1+1
      11.0.33.1+1
    """),
    vendor("Oracle", "oracle", versions = """
      27.0.1.1
      26.0.2.0
      25.0.5.1
      24.0.2.0
      23.0.2.0
      22.0.2.0
      21.0.12.0
      17.0.12.0
    """),
    vendor("SapMachine", "sapmchn", versions = """
      27.0.1.1
      26.0.2+1
      25.0.5.1
      21.0.13.1
      17.0.20+1
    """),
    vendor("Semeru", "sem", versions = """
      27.0.1.0
      26.0.1.0
      25.0.4.1+1
      24.0.2.0
      23.0.0.0
      22.0.2.0
      21.0.2.0
      17.0.20
      11.0.32
      8.0.482.1
    """),
    vendor("Temurin", "tem", versions = """
      27.0.1.1+4
      26.0.2.1+1
      25.0.5.1+2
      21.0.13.0+9
      17.0.20.1+1
      11.0.32.1+1
      8.0.504.0+1
    """),
    vendor("Tencent", "kona", versions = """
      25.0.5.1+1
      21.0.13.1+1
      17.0.21.1+1
      11.0.33.1+1
      8.0.514.0
    """)
  )

  val releases: List<SdkmanJavaRelease> = vendors.flatMap(SdkmanJavaVendor::releases)
  val identifiers: Set<String> = releases.mapTo(linkedSetOf(), SdkmanJavaRelease::identifier)
  val defaultRelease: SdkmanJavaRelease = releases.first { it.identifier == DEFAULT_IDENTIFIER }

  fun contains(identifier: String): Boolean = identifier in identifiers

  fun search(query: String): List<SdkmanJavaVendor> {
    val normalized = query.trim().lowercase()
    if (normalized.isEmpty()) return vendors
    return vendors.mapNotNull { vendor ->
      val matching = vendor.releases.filter { release ->
        release.version.lowercase().contains(normalized) ||
          release.identifier.lowercase().contains(normalized) ||
          release.vendor.lowercase().contains(normalized) ||
          release.vendorCode.lowercase().contains(normalized)
      }
      matching.takeIf { it.isNotEmpty() }?.let {
        vendor.copy(releases = it)
      }
    }
  }
}
