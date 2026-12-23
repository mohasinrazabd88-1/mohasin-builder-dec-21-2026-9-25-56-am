package com.example.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class ApkManifestInfo(
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val appLabel: String?,
    val appLabelIsResourceRef: Boolean,
    val minSdkVersion: Int?,
    val targetSdkVersion: Int?,
    val debuggable: Boolean,
    val permissions: List<String>
)

data class ApkManifestPatch(
    val appLabel: String? = null,
    val versionName: String? = null,
    val versionCode: Int? = null,
    val packageName: String? = null,
    val debuggable: Boolean? = null,
    val permissions: List<String>
)

/**
 * Pure Kotlin parser and patcher for Android binary XML (AXML) AndroidManifest.xml files.
 * Preserves the resource map, namespaces, unknown attributes, and unknown chunks so patched
 * manifests pass Android AssetManager / PackageManager verification cleanly.
 */
object AxmlEditor {

    private const val CHUNK_AXML_FILE: Int = 0x0003
    private const val CHUNK_STRING_POOL: Int = 0x0001
    private const val CHUNK_RESOURCE_MAP: Int = 0x0180
    private const val CHUNK_START_NAMESPACE: Int = 0x0100
    private const val CHUNK_END_NAMESPACE: Int = 0x0101
    private const val CHUNK_START_ELEMENT: Int = 0x0102
    private const val CHUNK_END_ELEMENT: Int = 0x0103
    private const val CHUNK_CDATA: Int = 0x0104

    private const val FLAG_UTF8 = 1 shl 8

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val RES_LABEL = 0x01010001
    private const val RES_NAME = 0x01010003
    private const val RES_DEBUGGABLE = 0x0101000f
    private const val RES_MIN_SDK = 0x0101020c
    private const val RES_VERSION_CODE = 0x0101021b
    private const val RES_VERSION_NAME = 0x0101021c
    private const val RES_TARGET_SDK = 0x01010270

    fun inspect(axmlBytes: ByteArray): ApkManifestInfo {
        val doc = parse(axmlBytes)
        return doc.extractInfo()
    }

    fun patch(axmlBytes: ByteArray, patch: ApkManifestPatch): ByteArray {
        val doc = parse(axmlBytes)
        doc.applyPatch(patch)
        return doc.encode()
    }

    private fun parse(bytes: ByteArray): AxmlDocument {
        require(bytes.size >= 8) { "Invalid AndroidManifest.xml (file too small)." }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.getShort().toInt() and 0xFFFF
        val fileHeaderSize = buf.getShort().toInt() and 0xFFFF
        val totalSize = buf.getInt()
        require(fileType == CHUNK_AXML_FILE && fileHeaderSize >= 8) {
            "Not a valid binary AndroidManifest.xml (AXML)."
        }
        val limit = totalSize.coerceAtMost(bytes.size)
        var pos = fileHeaderSize

        val strings = mutableListOf<String>()
        var isUtf8Pool = false
        var styleCount = 0
        var styleOffsetsBytes = ByteArray(0)
        var styleDataBytes = ByteArray(0)
        var poolFlags = 0
        val resMap = mutableListOf<Int>()
        val chunks = mutableListOf<XmlChunk>()

        while (pos + 8 <= limit) {
            val chunkStart = pos
            val chunkType = buf.getShort(pos).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 8 || chunkStart + chunkSize > limit) break

            when (chunkType) {
                CHUNK_STRING_POOL -> {
                    val strCount = buf.getInt(chunkStart + 8)
                    styleCount = buf.getInt(chunkStart + 12)
                    poolFlags = buf.getInt(chunkStart + 16)
                    val stringsStart = buf.getInt(chunkStart + 20)
                    val stylesStart = buf.getInt(chunkStart + 24)
                    isUtf8Pool = (poolFlags and FLAG_UTF8) != 0

                    val offsetsStart = chunkStart + chunkHeaderSize
                    val strBase = chunkStart + stringsStart
                    for (i in 0 until strCount) {
                        val rel = buf.getInt(offsetsStart + i * 4)
                        val abs = strBase + rel
                        val str = if (isUtf8Pool) readUtf8String(bytes, abs, chunkStart + chunkSize)
                        else readUtf16String(buf, abs, chunkStart + chunkSize)
                        strings.add(str)
                    }
                    if (styleCount > 0 && stylesStart > 0) {
                        val styleOffStart = offsetsStart + strCount * 4
                        styleOffsetsBytes = bytes.copyOfRange(styleOffStart, styleOffStart + styleCount * 4)
                        styleDataBytes = bytes.copyOfRange(chunkStart + stylesStart, chunkStart + chunkSize)
                    }
                }

                CHUNK_RESOURCE_MAP -> {
                    val count = (chunkSize - chunkHeaderSize) / 4
                    var rPos = chunkStart + chunkHeaderSize
                    for (i in 0 until count) {
                        resMap.add(buf.getInt(rPos))
                        rPos += 4
                    }
                }

                CHUNK_START_NAMESPACE -> {
                    chunks.add(
                        XmlChunk.StartNamespace(
                            lineNumber = buf.getInt(chunkStart + 8),
                            comment = buf.getInt(chunkStart + 12),
                            prefix = buf.getInt(chunkStart + 16),
                            uri = buf.getInt(chunkStart + 20)
                        )
                    )
                }

                CHUNK_END_NAMESPACE -> {
                    chunks.add(
                        XmlChunk.EndNamespace(
                            lineNumber = buf.getInt(chunkStart + 8),
                            comment = buf.getInt(chunkStart + 12),
                            prefix = buf.getInt(chunkStart + 16),
                            uri = buf.getInt(chunkStart + 20)
                        )
                    )
                }

                CHUNK_START_ELEMENT -> {
                    val line = buf.getInt(chunkStart + 8)
                    val comment = buf.getInt(chunkStart + 12)
                    val extStart = chunkStart + chunkHeaderSize
                    val ns = buf.getInt(extStart)
                    val name = buf.getInt(extStart + 4)
                    val attrStart = buf.getShort(extStart + 8).toInt() and 0xFFFF
                    val attrSize = buf.getShort(extStart + 10).toInt() and 0xFFFF
                    val attrCount = buf.getShort(extStart + 12).toInt() and 0xFFFF
                    val idIndex = buf.getShort(extStart + 14).toInt() and 0xFFFF
                    val classIndex = buf.getShort(extStart + 16).toInt() and 0xFFFF
                    val styleIndex = buf.getShort(extStart + 18).toInt() and 0xFFFF

                    val attrs = mutableListOf<XmlAttribute>()
                    var aPos = extStart + attrStart
                    for (i in 0 until attrCount) {
                        if (aPos + 20 > chunkStart + chunkSize) break
                        attrs.add(
                            XmlAttribute(
                                ns = buf.getInt(aPos),
                                name = buf.getInt(aPos + 4),
                                rawValue = buf.getInt(aPos + 8),
                                typedValueSize = buf.getShort(aPos + 12).toInt() and 0xFFFF,
                                res0 = buf.get(aPos + 14).toInt() and 0xFF,
                                dataType = buf.get(aPos + 15).toInt() and 0xFF,
                                data = buf.getInt(aPos + 16)
                            )
                        )
                        aPos += if (attrSize >= 20) attrSize else 20
                    }
                    chunks.add(
                        XmlChunk.StartElement(
                            lineNumber = line,
                            comment = comment,
                            ns = ns,
                            name = name,
                            idIndex = idIndex,
                            classIndex = classIndex,
                            styleIndex = styleIndex,
                            attributes = attrs
                        )
                    )
                }

                CHUNK_END_ELEMENT -> {
                    chunks.add(
                        XmlChunk.EndElement(
                            lineNumber = buf.getInt(chunkStart + 8),
                            comment = buf.getInt(chunkStart + 12),
                            ns = buf.getInt(chunkStart + 16),
                            name = buf.getInt(chunkStart + 20)
                        )
                    )
                }

                CHUNK_CDATA -> {
                    chunks.add(
                        XmlChunk.CData(
                            lineNumber = buf.getInt(chunkStart + 8),
                            comment = buf.getInt(chunkStart + 12),
                            data = buf.getInt(chunkStart + 16),
                            typedValueSize = buf.getShort(chunkStart + 20).toInt() and 0xFFFF,
                            res0 = buf.get(chunkStart + 22).toInt() and 0xFF,
                            dataType = buf.get(chunkStart + 23).toInt() and 0xFF,
                            typedData = buf.getInt(chunkStart + 24)
                        )
                    )
                }

                else -> {
                    chunks.add(
                        XmlChunk.Raw(
                            rawBytes = bytes.copyOfRange(chunkStart, chunkStart + chunkSize)
                        )
                    )
                }
            }
            pos = chunkStart + chunkSize
        }

        return AxmlDocument(
            strings = strings,
            isUtf8Pool = isUtf8Pool,
            poolFlags = poolFlags,
            styleCount = styleCount,
            styleOffsetsBytes = styleOffsetsBytes,
            styleDataBytes = styleDataBytes,
            resMap = resMap,
            chunks = chunks
        )
    }

    private fun readUtf8String(bytes: ByteArray, start: Int, end: Int): String {
        var pos = start
        if (pos >= end) return ""
        // Skip UTF-16 length (1 or 2 bytes)
        val u16First = bytes[pos++].toInt() and 0xFF
        if ((u16First and 0x80) != 0 && pos < end) pos++
        if (pos >= end) return ""
        // Read UTF-8 byte length (1 or 2 bytes)
        var byteLen = bytes[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0 && pos < end) {
            byteLen = ((byteLen and 0x7F) shl 8) or (bytes[pos++].toInt() and 0xFF)
        }
        val safeEnd = (pos + byteLen).coerceAtMost(end)
        return String(bytes, pos, (safeEnd - pos).coerceAtLeast(0), StandardCharsets.UTF_8)
    }

    private fun readUtf16String(buf: ByteBuffer, start: Int, end: Int): String {
        if (start + 2 > end) return ""
        var pos = start
        var charLen = buf.getShort(pos).toInt() and 0xFFFF
        pos += 2
        if ((charLen and 0x8000) != 0 && pos + 2 <= end) {
            val low = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2
            charLen = ((charLen and 0x7FFF) shl 16) or low
        }
        val chars = CharArray(charLen.coerceAtMost(((end - pos) / 2).coerceAtLeast(0)))
        for (i in chars.indices) {
            chars[i] = (buf.getShort(pos + i * 2).toInt() and 0xFFFF).toChar()
        }
        return String(chars)
    }

    private class AxmlDocument(
        val strings: MutableList<String>,
        val isUtf8Pool: Boolean,
        val poolFlags: Int,
        val styleCount: Int,
        val styleOffsetsBytes: ByteArray,
        val styleDataBytes: ByteArray,
        val resMap: MutableList<Int>,
        val chunks: MutableList<XmlChunk>
    ) {
        private fun str(idx: Int): String =
            if (idx in strings.indices) strings[idx] else ""

        private fun resIdFor(idx: Int): Int =
            if (idx in resMap.indices) resMap[idx] else 0

        private fun findOrAddString(value: String): Int {
            // Prefer existing non-resMap entry so resource-id mapping stays untouched.
            for (i in resMap.size until strings.size) {
                if (strings[i] == value) return i
            }
            for (i in 0 until resMap.size.coerceAtMost(strings.size)) {
                if (strings[i] == value && resMap[i] == 0) return i
            }
            // If exact match exists anywhere in strings, safe for literal string values.
            val existing = strings.indexOf(value)
            if (existing >= 0) return existing
            strings.add(value)
            return strings.lastIndex
        }

        private fun ensureAttrName(name: String, resId: Int): Int {
            val existingIdx = resMap.indexOf(resId)
            if (existingIdx >= 0 && existingIdx in strings.indices) {
                return existingIdx
            }
            val insertIdx = resMap.size.coerceAtMost(strings.size)
            strings.add(insertIdx, name)
            resMap.add(insertIdx, resId)
            // Shift all existing string indices >= insertIdx up by 1.
            shiftIndices(insertIdx)
            return insertIdx
        }

        private fun shiftIndices(fromInclusive: Int) {
            fun s(i: Int): Int = if (i >= fromInclusive) i + 1 else i
            for (chunk in chunks) {
                when (chunk) {
                    is XmlChunk.StartNamespace -> {
                        chunk.comment = s(chunk.comment)
                        chunk.prefix = s(chunk.prefix)
                        chunk.uri = s(chunk.uri)
                    }

                    is XmlChunk.EndNamespace -> {
                        chunk.comment = s(chunk.comment)
                        chunk.prefix = s(chunk.prefix)
                        chunk.uri = s(chunk.uri)
                    }

                    is XmlChunk.StartElement -> {
                        chunk.comment = s(chunk.comment)
                        chunk.ns = s(chunk.ns)
                        chunk.name = s(chunk.name)
                        for (attr in chunk.attributes) {
                            attr.ns = s(attr.ns)
                            attr.name = s(attr.name)
                            attr.rawValue = s(attr.rawValue)
                            if (attr.dataType == TYPE_STRING) {
                                attr.data = s(attr.data)
                            }
                        }
                    }

                    is XmlChunk.EndElement -> {
                        chunk.comment = s(chunk.comment)
                        chunk.ns = s(chunk.ns)
                        chunk.name = s(chunk.name)
                    }

                    is XmlChunk.CData -> {
                        chunk.comment = s(chunk.comment)
                        chunk.data = s(chunk.data)
                        if (chunk.dataType == TYPE_STRING) {
                            chunk.typedData = s(chunk.typedData)
                        }
                    }

                    is XmlChunk.Raw -> Unit
                }
            }
        }

        private fun findAndroidNsIndex(): Int {
            for (chunk in chunks) {
                if (chunk is XmlChunk.StartNamespace && str(chunk.uri) == ANDROID_NS) {
                    return chunk.uri
                }
            }
            return findOrAddString(ANDROID_NS)
        }

        private fun attrByResOrName(
            el: XmlChunk.StartElement,
            resId: Int?,
            name: String,
            requireNoNs: Boolean = false
        ): XmlAttribute? {
            return el.attributes.firstOrNull { attr ->
                if (requireNoNs && attr.ns != -1) return@firstOrNull false
                if (resId != null && resIdFor(attr.name) == resId) return@firstOrNull true
                str(attr.name) == name && (requireNoNs || attr.ns == -1 || str(attr.ns) == ANDROID_NS)
            }
        }

        private fun sortAndFixSpecialIndices(el: XmlChunk.StartElement) {
            el.attributes.sortWith { a, b ->
                val aNs = a.ns != -1
                val bNs = b.ns != -1
                when {
                    aNs && !bNs -> -1
                    !aNs && bNs -> 1
                    aNs && bNs -> {
                        val ra = resIdFor(a.name).let { if (it == 0) Int.MAX_VALUE else it }
                        val rb = resIdFor(b.name).let { if (it == 0) Int.MAX_VALUE else it }
                        ra.compareTo(rb)
                    }
                    else -> 0
                }
            }
            el.idIndex = 0
            el.classIndex = 0
            el.styleIndex = 0
            el.attributes.forEachIndexed { idx, attr ->
                if (attr.ns == -1) {
                    when (str(attr.name)) {
                        "id" -> el.idIndex = idx + 1
                        "class" -> el.classIndex = idx + 1
                        "style" -> el.styleIndex = idx + 1
                    }
                }
            }
        }

        private fun setStringAttr(
            el: XmlChunk.StartElement,
            nsIdx: Int,
            attrName: String,
            resId: Int?,
            value: String
        ) {
            val valIdx = findOrAddString(value)
            val existing = attrByResOrName(el, resId, attrName, requireNoNs = (nsIdx == -1))
            if (existing != null) {
                existing.rawValue = valIdx
                existing.dataType = TYPE_STRING
                existing.data = valIdx
            } else {
                val nameIdx = if (resId != null) ensureAttrName(attrName, resId) else findOrAddString(attrName)
                el.attributes.add(
                    XmlAttribute(
                        ns = nsIdx,
                        name = nameIdx,
                        rawValue = valIdx,
                        typedValueSize = 8,
                        res0 = 0,
                        dataType = TYPE_STRING,
                        data = valIdx
                    )
                )
            }
            sortAndFixSpecialIndices(el)
        }

        private fun setIntAttr(
            el: XmlChunk.StartElement,
            nsIdx: Int,
            attrName: String,
            resId: Int,
            value: Int
        ) {
            val existing = attrByResOrName(el, resId, attrName)
            if (existing != null) {
                existing.rawValue = -1
                existing.dataType = TYPE_INT_DEC
                existing.data = value
            } else {
                val nameIdx = ensureAttrName(attrName, resId)
                el.attributes.add(
                    XmlAttribute(
                        ns = nsIdx,
                        name = nameIdx,
                        rawValue = -1,
                        typedValueSize = 8,
                        res0 = 0,
                        dataType = TYPE_INT_DEC,
                        data = value
                    )
                )
            }
            sortAndFixSpecialIndices(el)
        }

        private fun setBoolAttr(
            el: XmlChunk.StartElement,
            nsIdx: Int,
            attrName: String,
            resId: Int,
            value: Boolean
        ) {
            val intVal = if (value) -1 else 0
            val existing = attrByResOrName(el, resId, attrName)
            if (existing != null) {
                existing.rawValue = -1
                existing.dataType = TYPE_INT_BOOLEAN
                existing.data = intVal
            } else {
                val nameIdx = ensureAttrName(attrName, resId)
                el.attributes.add(
                    XmlAttribute(
                        ns = nsIdx,
                        name = nameIdx,
                        rawValue = -1,
                        typedValueSize = 8,
                        res0 = 0,
                        dataType = TYPE_INT_BOOLEAN,
                        data = intVal
                    )
                )
            }
            sortAndFixSpecialIndices(el)
        }

        fun extractInfo(): ApkManifestInfo {
            var packageName = ""
            var versionName = ""
            var versionCode = 0
            var appLabel: String? = null
            var appLabelIsRef = false
            var minSdk: Int? = null
            var targetSdk: Int? = null
            var debuggable = false
            val perms = linkedSetOf<String>()

            var depth = 0
            for (chunk in chunks) {
                when (chunk) {
                    is XmlChunk.StartElement -> {
                        val tag = str(chunk.name)
                        if (depth == 0 && tag == "manifest") {
                            attrByResOrName(chunk, null, "package", requireNoNs = true)?.let {
                                if (it.dataType == TYPE_STRING) packageName = str(it.data)
                            }
                            attrByResOrName(chunk, RES_VERSION_NAME, "versionName")?.let {
                                versionName = when (it.dataType) {
                                    TYPE_STRING -> str(it.data)
                                    TYPE_REFERENCE -> "@res/0x${it.data.toUInt().toString(16)}"
                                    else -> ""
                                }
                            }
                            attrByResOrName(chunk, RES_VERSION_CODE, "versionCode")?.let {
                                if (it.dataType == TYPE_INT_DEC || it.dataType == TYPE_INT_HEX) {
                                    versionCode = it.data
                                }
                            }
                        } else if (depth == 1 && tag == "uses-sdk") {
                            attrByResOrName(chunk, RES_MIN_SDK, "minSdkVersion")?.let {
                                if (it.dataType == TYPE_INT_DEC || it.dataType == TYPE_INT_HEX) {
                                    minSdk = it.data
                                }
                            }
                            attrByResOrName(chunk, RES_TARGET_SDK, "targetSdkVersion")?.let {
                                if (it.dataType == TYPE_INT_DEC || it.dataType == TYPE_INT_HEX) {
                                    targetSdk = it.data
                                }
                            }
                        } else if (depth == 1 && (tag == "uses-permission" || tag == "uses-permission-sdk-23")) {
                            attrByResOrName(chunk, RES_NAME, "name")?.let {
                                val p = if (it.dataType == TYPE_STRING) str(it.data) else str(it.rawValue)
                                if (p.isNotBlank()) perms.add(p)
                            }
                        } else if (depth == 1 && tag == "application") {
                            attrByResOrName(chunk, RES_LABEL, "label")?.let {
                                when (it.dataType) {
                                    TYPE_STRING -> {
                                        appLabel = str(it.data)
                                        appLabelIsRef = false
                                    }
                                    TYPE_REFERENCE -> {
                                        appLabel = null
                                        appLabelIsRef = true
                                    }
                                }
                            }
                            attrByResOrName(chunk, RES_DEBUGGABLE, "debuggable")?.let {
                                if (it.dataType == TYPE_INT_BOOLEAN) {
                                    debuggable = it.data != 0
                                }
                            }
                        }
                        depth++
                    }

                    is XmlChunk.EndElement -> depth = (depth - 1).coerceAtLeast(0)
                    else -> Unit
                }
            }

            return ApkManifestInfo(
                packageName = packageName,
                versionName = versionName,
                versionCode = versionCode,
                appLabel = appLabel,
                appLabelIsResourceRef = appLabelIsRef,
                minSdkVersion = minSdk,
                targetSdkVersion = targetSdk,
                debuggable = debuggable,
                permissions = perms.toList()
            )
        }

        fun applyPatch(patch: ApkManifestPatch) {
            val androidNsIdx = findAndroidNsIndex()
            val desiredPerms = patch.permissions
                .map { ManifestPermissionPatcher.normalizePermissionName(it) }
                .filter { ManifestPermissionPatcher.isValidPermissionName(it) }
                .distinct()

            // Patch manifest & application attributes and track current permissions.
            var depth = 0
            val existingPerms = linkedSetOf<String>()
            val indicesToRemove = mutableSetOf<Int>()
            var removeDepth = -1

            var i = 0
            while (i < chunks.size) {
                val chunk = chunks[i]
                if (removeDepth >= 0) {
                    indicesToRemove.add(i)
                    when (chunk) {
                        is XmlChunk.StartElement -> depth++
                        is XmlChunk.EndElement -> {
                            depth = (depth - 1).coerceAtLeast(0)
                            if (depth == removeDepth) {
                                removeDepth = -1
                            }
                        }
                        else -> Unit
                    }
                    i++
                    continue
                }

                when (chunk) {
                    is XmlChunk.StartElement -> {
                        val tag = str(chunk.name)
                        if (depth == 0 && tag == "manifest") {
                            patch.packageName?.trim()?.takeIf { it.isNotBlank() }?.let {
                                setStringAttr(chunk, -1, "package", null, it)
                            }
                            patch.versionName?.trim()?.takeIf { it.isNotBlank() }?.let {
                                setStringAttr(chunk, androidNsIdx, "versionName", RES_VERSION_NAME, it)
                            }
                            patch.versionCode?.takeIf { it > 0 }?.let {
                                setIntAttr(chunk, androidNsIdx, "versionCode", RES_VERSION_CODE, it)
                            }
                        } else if (depth == 1 && tag == "application") {
                            patch.appLabel?.trim()?.takeIf { it.isNotBlank() }?.let {
                                setStringAttr(chunk, androidNsIdx, "label", RES_LABEL, it)
                            }
                            patch.debuggable?.let {
                                setBoolAttr(chunk, androidNsIdx, "debuggable", RES_DEBUGGABLE, it)
                            }
                        } else if (depth == 1 && (tag == "uses-permission" || tag == "uses-permission-sdk-23")) {
                            val nameAttr = attrByResOrName(chunk, RES_NAME, "name")
                            val permName = when {
                                nameAttr == null -> ""
                                nameAttr.dataType == TYPE_STRING -> str(nameAttr.data)
                                else -> str(nameAttr.rawValue)
                            }
                            if (permName.isNotBlank()) {
                                if (permName in desiredPerms && permName !in existingPerms) {
                                    existingPerms.add(permName)
                                } else {
                                    removeDepth = depth
                                    indicesToRemove.add(i)
                                }
                            }
                        }
                        depth++
                    }

                    is XmlChunk.EndElement -> depth = (depth - 1).coerceAtLeast(0)
                    else -> Unit
                }
                i++
            }

            if (indicesToRemove.isNotEmpty()) {
                val kept = ArrayList<XmlChunk>(chunks.size - indicesToRemove.size)
                chunks.forEachIndexed { idx, chunk ->
                    if (idx !in indicesToRemove) kept.add(chunk)
                }
                chunks.clear()
                chunks.addAll(kept)
            }

            // Add newly requested permissions right before <application>.
            val toAdd = desiredPerms.filter { it !in existingPerms }
            if (toAdd.isNotEmpty()) {
                val permTagIdx = findOrAddString("uses-permission")
                val nameAttrIdx = ensureAttrName("name", RES_NAME)
                val nsIdxNow = findAndroidNsIndex()
                val appChunkIdx = findApplicationStartIndex()
                val insertAt = if (appChunkIdx >= 0) appChunkIdx else findManifestEndIndex().coerceAtLeast(0)
                val newChunks = mutableListOf<XmlChunk>()
                for (perm in toAdd) {
                    val permStrIdx = findOrAddString(perm)
                    newChunks.add(
                        XmlChunk.StartElement(
                            lineNumber = 0,
                            comment = -1,
                            ns = -1,
                            name = permTagIdx,
                            idIndex = 0,
                            classIndex = 0,
                            styleIndex = 0,
                            attributes = mutableListOf(
                                XmlAttribute(
                                    ns = nsIdxNow,
                                    name = nameAttrIdx,
                                    rawValue = permStrIdx,
                                    typedValueSize = 8,
                                    res0 = 0,
                                    dataType = TYPE_STRING,
                                    data = permStrIdx
                                )
                            )
                        )
                    )
                    newChunks.add(
                        XmlChunk.EndElement(
                            lineNumber = 0,
                            comment = -1,
                            ns = -1,
                            name = permTagIdx
                        )
                    )
                }
                chunks.addAll(insertAt, newChunks)
            }
        }

        private fun findApplicationStartIndex(): Int {
            var depth = 0
            chunks.forEachIndexed { idx, chunk ->
                when (chunk) {
                    is XmlChunk.StartElement -> {
                        if (depth == 1 && str(chunk.name) == "application") return idx
                        depth++
                    }
                    is XmlChunk.EndElement -> depth = (depth - 1).coerceAtLeast(0)
                    else -> Unit
                }
            }
            return -1
        }

        private fun findManifestEndIndex(): Int {
            var depth = 0
            chunks.forEachIndexed { idx, chunk ->
                when (chunk) {
                    is XmlChunk.StartElement -> depth++
                    is XmlChunk.EndElement -> {
                        depth = (depth - 1).coerceAtLeast(0)
                        if (depth == 0 && str(chunk.name) == "manifest") return idx
                    }
                    else -> Unit
                }
            }
            return chunks.size
        }

        fun encode(): ByteArray {
            val bodyOut = ByteArrayOutputStream()
            bodyOut.write(encodeStringPool())
            if (resMap.isNotEmpty()) {
                bodyOut.write(encodeResourceMap())
            }
            for (chunk in chunks) {
                bodyOut.write(chunk.encode())
            }
            val body = bodyOut.toByteArray()
            val out = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            out.putShort(CHUNK_AXML_FILE.toShort())
            out.putShort(8.toShort())
            out.putInt(8 + body.size)
            out.put(body)
            return out.array()
        }

        private fun encodeStringPool(): ByteArray {
            val useUtf8 = if (styleCount > 0) isUtf8Pool else false
            val offsets = IntArray(strings.size)
            val dataOut = ByteArrayOutputStream()

            strings.forEachIndexed { idx, s ->
                offsets[idx] = dataOut.size()
                if (useUtf8) {
                    writeUtf8Length(dataOut, s.length)
                    val utf8 = s.toByteArray(StandardCharsets.UTF_8)
                    writeUtf8Length(dataOut, utf8.size)
                    dataOut.write(utf8)
                    dataOut.write(0)
                } else {
                    writeUtf16Length(dataOut, s.length)
                    for (ch in s) {
                        val code = ch.code
                        dataOut.write(code and 0xFF)
                        dataOut.write((code ushr 8) and 0xFF)
                    }
                    dataOut.write(0)
                    dataOut.write(0)
                }
            }
            // Align string data to 4-byte boundary.
            while (dataOut.size() % 4 != 0) dataOut.write(0)

            val strData = dataOut.toByteArray()
            val headerSize = 28
            val stringsStart = headerSize + offsets.size * 4 + styleOffsetsBytes.size
            val stylesStart = if (styleCount > 0 && styleDataBytes.isNotEmpty()) {
                stringsStart + strData.size
            } else {
                0
            }
            val totalChunkSize = stringsStart + strData.size + styleDataBytes.size
            val outFlags = if (useUtf8) {
                (poolFlags and FLAG_UTF8.inv()) or FLAG_UTF8
            } else {
                poolFlags and FLAG_UTF8.inv()
            } and (1 shl 0).inv() // Clear SORTED_FLAG since we may append new strings.

            val buf = ByteBuffer.allocate(totalChunkSize).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(CHUNK_STRING_POOL.toShort())
            buf.putShort(headerSize.toShort())
            buf.putInt(totalChunkSize)
            buf.putInt(strings.size)
            buf.putInt(styleCount)
            buf.putInt(outFlags)
            buf.putInt(stringsStart)
            buf.putInt(stylesStart)
            for (off in offsets) buf.putInt(off)
            if (styleOffsetsBytes.isNotEmpty()) buf.put(styleOffsetsBytes)
            buf.put(strData)
            if (styleDataBytes.isNotEmpty()) buf.put(styleDataBytes)
            return buf.array()
        }

        private fun encodeResourceMap(): ByteArray {
            val size = 8 + resMap.size * 4
            val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(CHUNK_RESOURCE_MAP.toShort())
            buf.putShort(8.toShort())
            buf.putInt(size)
            for (id in resMap) buf.putInt(id)
            return buf.array()
        }

        private fun writeUtf8Length(out: ByteArrayOutputStream, len: Int) {
            if (len <= 0x7F) {
                out.write(len)
            } else {
                out.write(((len ushr 8) and 0x7F) or 0x80)
                out.write(len and 0xFF)
            }
        }

        private fun writeUtf16Length(out: ByteArrayOutputStream, len: Int) {
            if (len <= 0x7FFF) {
                out.write(len and 0xFF)
                out.write((len ushr 8) and 0xFF)
            } else {
                val hi = ((len ushr 16) and 0x7FFF) or 0x8000
                val lo = len and 0xFFFF
                out.write(hi and 0xFF)
                out.write((hi ushr 8) and 0xFF)
                out.write(lo and 0xFF)
                out.write((lo ushr 8) and 0xFF)
            }
        }
    }

    private data class XmlAttribute(
        var ns: Int,
        var name: Int,
        var rawValue: Int,
        val typedValueSize: Int,
        val res0: Int,
        var dataType: Int,
        var data: Int
    )

    private sealed class XmlChunk {
        abstract fun encode(): ByteArray

        data class StartNamespace(
            val lineNumber: Int,
            var comment: Int,
            var prefix: Int,
            var uri: Int
        ) : XmlChunk() {
            override fun encode(): ByteArray {
                val b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(CHUNK_START_NAMESPACE.toShort())
                b.putShort(16.toShort())
                b.putInt(24)
                b.putInt(lineNumber)
                b.putInt(comment)
                b.putInt(prefix)
                b.putInt(uri)
                return b.array()
            }
        }

        data class EndNamespace(
            val lineNumber: Int,
            var comment: Int,
            var prefix: Int,
            var uri: Int
        ) : XmlChunk() {
            override fun encode(): ByteArray {
                val b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(CHUNK_END_NAMESPACE.toShort())
                b.putShort(16.toShort())
                b.putInt(24)
                b.putInt(lineNumber)
                b.putInt(comment)
                b.putInt(prefix)
                b.putInt(uri)
                return b.array()
            }
        }

        data class StartElement(
            val lineNumber: Int,
            var comment: Int,
            var ns: Int,
            var name: Int,
            var idIndex: Int,
            var classIndex: Int,
            var styleIndex: Int,
            val attributes: MutableList<XmlAttribute>
        ) : XmlChunk() {
            override fun encode(): ByteArray {
                val totalSize = 36 + attributes.size * 20
                val b = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(CHUNK_START_ELEMENT.toShort())
                b.putShort(16.toShort())
                b.putInt(totalSize)
                b.putInt(lineNumber)
                b.putInt(comment)
                b.putInt(ns)
                b.putInt(name)
                b.putShort(20.toShort()) // attributeStart
                b.putShort(20.toShort()) // attributeSize
                b.putShort(attributes.size.toShort())
                b.putShort(idIndex.toShort())
                b.putShort(classIndex.toShort())
                b.putShort(styleIndex.toShort())
                for (a in attributes) {
                    b.putInt(a.ns)
                    b.putInt(a.name)
                    b.putInt(a.rawValue)
                    b.putShort(8.toShort())
                    b.put(0.toByte())
                    b.put(a.dataType.toByte())
                    b.putInt(a.data)
                }
                return b.array()
            }
        }

        data class EndElement(
            val lineNumber: Int,
            var comment: Int,
            var ns: Int,
            var name: Int
        ) : XmlChunk() {
            override fun encode(): ByteArray {
                val b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(CHUNK_END_ELEMENT.toShort())
                b.putShort(16.toShort())
                b.putInt(24)
                b.putInt(lineNumber)
                b.putInt(comment)
                b.putInt(ns)
                b.putInt(name)
                return b.array()
            }
        }

        data class CData(
            val lineNumber: Int,
            var comment: Int,
            var data: Int,
            val typedValueSize: Int,
            val res0: Int,
            val dataType: Int,
            var typedData: Int
        ) : XmlChunk() {
            override fun encode(): ByteArray {
                val b = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(CHUNK_CDATA.toShort())
                b.putShort(16.toShort())
                b.putInt(28)
                b.putInt(lineNumber)
                b.putInt(comment)
                b.putInt(data)
                b.putShort(typedValueSize.toShort())
                b.put(res0.toByte())
                b.put(dataType.toByte())
                b.putInt(typedData)
                return b.array()
            }
        }

        data class Raw(val rawBytes: ByteArray) : XmlChunk() {
            override fun encode(): ByteArray = rawBytes
        }
    }
}
