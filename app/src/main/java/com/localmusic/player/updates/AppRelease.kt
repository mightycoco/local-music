package com.localmusic.player.updates

data class ReleaseApk(
    val url: String,
    val sizeBytes: Long,
    val sha256: String? = null
)

data class AppRelease(
    val versionName: String,
    val tagName: String,
    val notes: String,
    val pageUrl: String,
    val apk: ReleaseApk
)

interface ReleaseRepository {
    /** Null means that the repository has no published release. */
    suspend fun latestRelease(): AppRelease?
}

/** Stable app versions are compared numerically, never lexicographically. */
@ConsistentCopyVisibility
data class StableVersion private constructor(
    val major: Long,
    val minor: Long,
    val patch: Long
) : Comparable<StableVersion> {
    override fun compareTo(other: StableVersion): Int =
        compareValuesBy(this, other, StableVersion::major, StableVersion::minor, StableVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val FORMAT = Regex("^v?((?:0|[1-9][0-9]*))\\.((?:0|[1-9][0-9]*))\\.((?:0|[1-9][0-9]*))$")

        fun parse(value: String): StableVersion? {
            val match = FORMAT.matchEntire(value) ?: return null
            return StableVersion(
                major = match.groupValues[1].toLongOrNull() ?: return null,
                minor = match.groupValues[2].toLongOrNull() ?: return null,
                patch = match.groupValues[3].toLongOrNull() ?: return null
            )
        }
    }
}
