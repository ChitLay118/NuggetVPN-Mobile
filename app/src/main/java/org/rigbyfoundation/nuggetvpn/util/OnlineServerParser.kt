package org.rigbyfoundation.nuggetvpn.util

import org.rigbyfoundation.nuggetvpn.data.models.CountryServerGroup
import org.rigbyfoundation.nuggetvpn.data.models.OnlineServer
import java.util.UUID

object OnlineServerParser {

    // Matches "# ===== COUNTRY (N keys) =====" or "# ===== COUNTRY ====="
    private val countryHeaderRegex = Regex("""^#\s*={2,}\s*([A-Za-z0-9_\-\s]+?)(?:\s*\([^)]*\))?\s*={2,}""")

    fun parse(content: String): List<CountryServerGroup> {
        val groups = mutableListOf<CountryServerGroup>()
        var currentCountry = "General"
        val currentServers = mutableListOf<OnlineServer>()
        var countryIndex = 1

        content.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("#")) {
                val match = countryHeaderRegex.find(line)
                if (match != null) {
                    val countryCode = match.groupValues[1].trim()
                    if (countryCode.isNotEmpty()) {
                        if (currentServers.isNotEmpty()) {
                            groups.add(CountryServerGroup(currentCountry, currentServers.toList()))
                            currentServers.clear()
                        }
                        currentCountry = countryCode
                        countryIndex = 1
                    }
                }
            } else if (line.startsWith("ss://", ignoreCase = true)) {
                val serverName = "$currentCountry Server $countryIndex"
                currentServers.add(
                    OnlineServer(
                        id = UUID.randomUUID().toString(),
                        country = currentCountry,
                        name = serverName,
                        key = line
                    )
                )
                countryIndex++
            }
        }

        if (currentServers.isNotEmpty()) {
            groups.add(CountryServerGroup(currentCountry, currentServers.toList()))
        }

        return groups
    }

    /**
     * Converts a 2-letter ISO country code into Unicode flag emoji.
     * Falls back to a globe icon for other strings.
     */
    fun getCountryFlag(countryCode: String): String {
        val clean = countryCode.trim().uppercase()
        if (clean.length == 2 && clean.all { it in 'A'..'Z' }) {
            val first = Character.codePointAt(clean, 0) - 0x41 + 0x1F1E6
            val second = Character.codePointAt(clean, 1) - 0x41 + 0x1F1E6
            return String(Character.toChars(first)) + String(Character.toChars(second))
        }
        return "🌐"
    }
}
