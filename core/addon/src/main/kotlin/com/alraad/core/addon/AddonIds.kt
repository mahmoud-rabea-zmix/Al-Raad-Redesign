package com.alraad.core.addon

import java.security.MessageDigest

/** Stable, file-safe id for an add-on: the same repository and name always give the same id. */
object AddonIds {
    private const val ID_LENGTH = 16

    fun of(
        repositoryUrl: String,
        internalName: String,
    ): String =
        MessageDigest
            .getInstance("SHA-1")
            .digest("$repositoryUrl|$internalName".toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
            .take(ID_LENGTH)
}
