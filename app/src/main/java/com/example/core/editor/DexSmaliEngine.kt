package com.example.core.editor

import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.DexFile
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue
import com.android.tools.smali.dexlib2.rewriter.DexRewriter
import com.android.tools.smali.dexlib2.rewriter.EncodedValueRewriter
import com.android.tools.smali.dexlib2.rewriter.MethodRewriter
import com.android.tools.smali.dexlib2.rewriter.Rewriter
import com.android.tools.smali.dexlib2.rewriter.RewriterModule
import com.android.tools.smali.dexlib2.rewriter.Rewriters
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.android.tools.smali.smali.smaliFlexLexer
import com.android.tools.smali.smali.smaliParser
import com.android.tools.smali.smali.smaliTreeWalker
import org.antlr.runtime.CommonTokenStream
import org.antlr.runtime.tree.CommonTreeNodeStream
import java.io.StringReader
import java.io.StringWriter


data class DexClassSummary(
    val descriptor: String, // e.g. Lcom/example/Foo;
    val displayName: String,
    val methodCount: Int,
    val fieldCount: Int
)

sealed class SmaliAssembleResult {
    data class Success(val updatedDexBytes: ByteArray, val classDescriptor: String) : SmaliAssembleResult()
    data class Error(val message: String) : SmaliAssembleResult()
}

/**
 * On-device DEX bytecode studio powered by Google's `com.android.tools.smali`
 * (dexlib2, baksmali, and smali assembler). Supports browsing classes, editing
 * DEX string pools safely, disassembling classes to Smali, and re-assembling
 * modified Smali classes back into a valid `.dex` file.
 */
object DexSmaliEngine {

    fun listClasses(dexBytes: ByteArray, query: String = "", limit: Int = 500): List<DexClassSummary> {
        val dex = loadDex(dexBytes)
        val filter = query.trim().lowercase()
        return dex.classes
            .asSequence()
            .filter { cls ->
                filter.isEmpty() || cls.type.lowercase().contains(filter)
            }
            .take(limit)
            .map { cls ->
                val pretty = cls.type.removePrefix("L").removeSuffix(";").replace('/', '.')
                DexClassSummary(
                    descriptor = cls.type,
                    displayName = pretty,
                    methodCount = cls.methods.count(),
                    fieldCount = cls.fields.count()
                )
            }
            .sortedBy { it.displayName }
            .toList()
    }

    fun listStrings(dexBytes: ByteArray, query: String = "", limit: Int = 500): List<String> {
        val dex = loadDex(dexBytes)
        val filter = query.trim().lowercase()
        val seen = linkedSetOf<String>()
        for (i in 0 until dex.stringSection.size) {
            val s = dex.stringSection[i]
            if (s.isNotEmpty() && (filter.isEmpty() || s.lowercase().contains(filter))) {
                seen.add(s)
                if (seen.size >= limit) break
            }
        }
        return seen.toList()
    }

    /**
     * Safely rewrites matching string literals inside `const-string` / `const-string/jumbo`
     * instructions and `StringEncodedValue` field/annotation values without corrupting
     * class, method, or field descriptors.
     */
    fun replaceStrings(dexBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        if (replacements.isEmpty()) return dexBytes
        val dex = loadDex(dexBytes)
        val rewriter = DexRewriter(object : RewriterModule() {
            override fun getMethodRewriter(rewriters: Rewriters): Rewriter<Method> {
                return object : MethodRewriter(rewriters) {
                    override fun rewrite(method: Method): Method {
                        val rewrittenMethod = super.rewrite(method)
                        val impl = rewrittenMethod.implementation ?: return rewrittenMethod
                        val mutableImpl = MutableMethodImplementation(impl)
                        var modified = false
                        val insns = mutableImpl.instructions
                        for (index in insns.indices) {
                            val insn = insns[index]
                            if ((insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
                                insn is ReferenceInstruction && insn is OneRegisterInstruction
                            ) {
                                val ref = insn.reference as? StringReference ?: continue
                                val nextVal = replacements[ref.string] ?: continue
                                val newRef = ImmutableStringReference(nextVal)
                                val newInsn = if (insn.opcode == Opcode.CONST_STRING_JUMBO) {
                                    BuilderInstruction31c(Opcode.CONST_STRING_JUMBO, insn.registerA, newRef)
                                } else {
                                    BuilderInstruction21c(Opcode.CONST_STRING, insn.registerA, newRef)
                                }
                                mutableImpl.replaceInstruction(index, newInsn)
                                modified = true
                            }
                        }
                        return if (modified) {
                            ImmutableMethod(
                                rewrittenMethod.definingClass,
                                rewrittenMethod.name,
                                rewrittenMethod.parameters,
                                rewrittenMethod.returnType,
                                rewrittenMethod.accessFlags,
                                rewrittenMethod.annotations,
                                rewrittenMethod.hiddenApiRestrictions,
                                mutableImpl
                            )
                        } else {
                            rewrittenMethod
                        }
                    }
                }
            }

            override fun getEncodedValueRewriter(rewriters: Rewriters): Rewriter<EncodedValue> {
                return object : EncodedValueRewriter(rewriters) {
                    override fun rewrite(encodedValue: EncodedValue): EncodedValue {
                        if (encodedValue is StringEncodedValue) {
                            val replacement = replacements[encodedValue.value]
                            if (replacement != null) {
                                return ImmutableStringEncodedValue(replacement)
                            }
                        }
                        return super.rewrite(encodedValue)
                    }
                }
            }
        })
        val rewritten: DexFile = rewriter.dexFileRewriter.rewrite(dex)
        return writeDexToBytes(rewritten, dex.opcodes)
    }

    fun disassembleClass(dexBytes: ByteArray, classDescriptor: String): String {
        val dex = loadDex(dexBytes)
        val target = dex.classes.firstOrNull { it.type == classDescriptor }
            ?: throw IllegalArgumentException("Kelas tidak ditemukan dalam DEX: $classDescriptor")
        val options = BaksmaliOptions().apply {
            apiLevel = dex.opcodes.api
            localsDirective = true
            parameterRegisters = true
            debugInfo = false
        }
        val sw = StringWriter()
        BaksmaliWriter(sw).use { writer ->
            val def = ClassDefinition(options, target)
            def.writeTo(writer)
        }
        return sw.toString()
    }

    /**
     * Assembles a single Smali class definition and merges it back into `originalDexBytes`
     * (replacing the class with the same descriptor if present).
     */
    fun assembleAndReplaceClass(
        originalDexBytes: ByteArray,
        smaliSource: String,
        targetDescriptor: String? = null
    ): SmaliAssembleResult {
        return try {
            val originalDex = loadDex(originalDexBytes)
            val opcodes = originalDex.opcodes
            val dexBuilder = DexBuilder(opcodes)

            val lexer = smaliFlexLexer(StringReader(smaliSource), opcodes.api)
            val tokens = CommonTokenStream(lexer)
            val parser = smaliParser(tokens).apply {
                setApiLevel(opcodes.api)
                setAllowOdex(false)
            }
            val result = parser.smali_file()
            if (parser.numberOfSyntaxErrors > 0 || lexer.numberOfSyntaxErrors > 0) {
                return SmaliAssembleResult.Error(
                    "Ditemukan ${parser.numberOfSyntaxErrors + lexer.numberOfSyntaxErrors} kesalahan sintaks Smali. Periksa baris yang diedit."
                )
            }

            val treeStream = CommonTreeNodeStream(result.tree).apply {
                setTokenStream(tokens)
            }
            val walker = smaliTreeWalker(treeStream).apply {
                setApiLevel(opcodes.api)
                setDexBuilder(dexBuilder)
            }
            val assembledClass = walker.smali_file()
            if (walker.numberOfSyntaxErrors > 0) {
                return SmaliAssembleResult.Error(
                    "Kesalahan struktur Smali (${walker.numberOfSyntaxErrors} error). Pastikan register dan tipe data valid."
                )
            }

            val assembledTemp = MemoryDataStore()
            dexBuilder.writeTo(assembledTemp)
            val newDex = DexBackedDexFile.fromInputStream(
                opcodes,
                java.io.ByteArrayInputStream(assembledTemp.data.copyOf(assembledTemp.size))
            )
            val newClassDef = newDex.classes.firstOrNull()
                ?: return SmaliAssembleResult.Error("Kode Smali tidak menghasilkan definisi kelas.")
            val replaceType = targetDescriptor ?: newClassDef.type

            val mergedClasses = mutableListOf<ClassDef>()
            var replaced = false
            for (cls in originalDex.classes) {
                if (cls.type == replaceType || cls.type == newClassDef.type) {
                    if (!replaced) {
                        mergedClasses.add(newClassDef)
                        replaced = true
                    }
                } else {
                    mergedClasses.add(cls)
                }
            }
            if (!replaced) {
                mergedClasses.add(newClassDef)
            }

            val mergedDex = ImmutableDexFile(opcodes, mergedClasses)
            val updatedBytes = writeDexToBytes(mergedDex, opcodes)
            SmaliAssembleResult.Success(updatedBytes, newClassDef.type)
        } catch (e: Exception) {
            SmaliAssembleResult.Error(
                "Gagal merakit Smali: ${e.message ?: e::class.java.simpleName}"
            )
        }
    }

    /**
     * Creates a minimal valid DEX file from a single Smali class source (useful for
     * testing or standalone Smali compilation!).
     */
    fun compileStandaloneSmali(smaliSource: String, apiLevel: Int = 24): SmaliAssembleResult {
        return try {
            val opcodes = Opcodes.forApi(apiLevel)
            val dexBuilder = DexBuilder(opcodes)
            val lexer = smaliFlexLexer(StringReader(smaliSource), apiLevel)
            val tokens = CommonTokenStream(lexer)
            val parser = smaliParser(tokens).apply {
                setApiLevel(apiLevel)
            }
            val result = parser.smali_file()
            if (parser.numberOfSyntaxErrors > 0 || lexer.numberOfSyntaxErrors > 0) {
                return SmaliAssembleResult.Error("Kesalahan sintaks Smali (${parser.numberOfSyntaxErrors} error).")
            }
            val treeStream = CommonTreeNodeStream(result.tree).apply { setTokenStream(tokens) }
            val walker = smaliTreeWalker(treeStream).apply {
                setApiLevel(apiLevel)
                setDexBuilder(dexBuilder)
            }
            walker.smali_file()
            if (walker.numberOfSyntaxErrors > 0) {
                return SmaliAssembleResult.Error("Kesalahan struktur Smali (${walker.numberOfSyntaxErrors} error).")
            }
            val store = MemoryDataStore()
            dexBuilder.writeTo(store)
            val bytes = store.data.copyOf(store.size)
            val check = DexBackedDexFile.fromInputStream(opcodes, java.io.ByteArrayInputStream(bytes))
            val clsName = check.classes.firstOrNull()?.type ?: ""
            SmaliAssembleResult.Success(bytes, clsName)
        } catch (e: Exception) {
            SmaliAssembleResult.Error("Gagal compile Smali: ${e.message ?: e::class.java.simpleName}")
        }
    }

    /**
     * Inspects raw DEX header fields (magic, version, file_size, SHA-1 signature, Adler32 checksum)
     * plus structural counts via dexlib2.
     */
    fun inspectDexProperty(dexBytes: ByteArray): DexPropertyInfo {
        require(dexBytes.size >= 112) { "Ukuran file DEX terlalu kecil (${dexBytes.size} B)." }
        val magic = String(dexBytes, 0, 8, Charsets.US_ASCII).replace('\n', ' ').trim()
        val version = String(dexBytes, 4, 3, Charsets.US_ASCII)
        val bb = java.nio.ByteBuffer.wrap(dexBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val storedChecksum = bb.getInt(8).toLong() and 0xFFFFFFFFL
        val storedSig = dexBytes.copyOfRange(12, 32).joinToString("") { "%02x".format(it) }
        val storedFileSize = bb.getInt(32).toLong() and 0xFFFFFFFFL

        val computedAdler = java.util.zip.Adler32().apply {
            update(dexBytes, 12, dexBytes.size - 12)
        }.value
        val computedSig = java.security.MessageDigest.getInstance("SHA-1")
            .apply { update(dexBytes, 32, dexBytes.size - 32) }
            .digest()
            .joinToString("") { "%02x".format(it) }

        val dex = loadDex(dexBytes)
        return DexPropertyInfo(
            magic = magic,
            version = version,
            actualSizeBytes = dexBytes.size.toLong(),
            headerFileSize = storedFileSize,
            storedChecksumHex = "%08x".format(storedChecksum),
            computedChecksumHex = "%08x".format(computedAdler),
            storedSignatureHex = storedSig,
            computedSignatureHex = computedSig,
            isHeaderValid = storedFileSize == dexBytes.size.toLong() &&
                storedChecksum == computedAdler &&
                storedSig == computedSig,
            classCount = dex.classSection.size,
            methodCount = dex.methodSection.size,
            fieldCount = dex.fieldSection.size,
            stringCount = dex.stringSection.size,
            typeCount = dex.typeSection.size
        )
    }

    /**
     * Recomputes and writes valid DEX `file_size`, SHA-1 `signature`, and Adler32 `checksum`
     * header fields in place (safe post-patch repair).
     */
    fun repairDexHeader(dexBytes: ByteArray): ByteArray {
        require(dexBytes.size >= 112) { "Ukuran file DEX terlalu kecil untuk diperbaiki." }
        val out = dexBytes.copyOf()
        val bb = java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.putInt(32, out.size)
        val sha1 = java.security.MessageDigest.getInstance("SHA-1")
            .apply { update(out, 32, out.size - 32) }
            .digest()
        System.arraycopy(sha1, 0, out, 12, 20)
        val adler = java.util.zip.Adler32().apply {
            update(out, 12, out.size - 12)
        }.value
        bb.putInt(8, adler.toInt())
        return out
    }

    /**
     * Disassembles DEX classes to `.smali` files organized by package inside a ZIP archive.
     */
    fun exportDexToSmaliZip(
        dexBytes: ByteArray,
        outputZip: java.io.File,
        classFilter: String = "",
        maxClasses: Int = 1500
    ): com.example.core.tools.FileOpResult<Int> {
        return try {
            val dex = loadDex(dexBytes)
            val options = BaksmaliOptions()
            val filter = classFilter.trim().lowercase()
            var count = 0
            outputZip.parentFile?.mkdirs()
            java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(outputZip))).use { zos ->
                for (cls in dex.classes) {
                    if (filter.isNotEmpty() && !cls.type.lowercase().contains(filter)) continue
                    val relPath = cls.type.removePrefix("L").removeSuffix(";") + ".smali"
                    val sw = StringWriter()
                    val bw = BaksmaliWriter(sw)
                    ClassDefinition(options, cls).writeTo(bw)
                    bw.flush()
                    zos.putNextEntry(java.util.zip.ZipEntry(relPath))
                    zos.write(sw.toString().toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                    count++
                    if (count >= maxClasses) break
                }
            }
            com.example.core.tools.FileOpResult.Success(
                count,
                "Dex2Smali selesai: $count class diekspor ke ${outputZip.name}."
            )
        } catch (e: Exception) {
            com.example.core.tools.FileOpResult.Error("Gagal Dex2Smali: ${e.message ?: e::class.java.simpleName}")
        }
    }

    /**
     * Extracts referenced internal DEX class descriptors (`Lcom/...;`) present inside Smali text
     * so users can jump straight to referenced classes that exist in the same DEX.
     */
    fun findJumpableClassDescriptors(
        smaliSource: String,
        availableDescriptors: Set<String>,
        excludeDescriptor: String? = null
    ): List<String> {
        val pattern = Regex("""L[a-zA-Z0-9_/$]+;""")
        val found = linkedSetOf<String>()
        for (match in pattern.findAll(smaliSource)) {
            val desc = match.value
            if (desc != excludeDescriptor && availableDescriptors.contains(desc)) {
                found.add(desc)
                if (found.size >= 40) break
            }
        }
        return found.toList()
    }

    /**
     * Merges 2 or more DEX byte arrays into a single combined DEX file using dexlib2.
     * Duplicate class descriptors keep their first occurrence (standard classpath precedence).
     */
    fun mergeDexFiles(dexBytesList: List<ByteArray>): ByteArray {
        require(dexBytesList.size >= 2) { "Pilih minimal 2 file DEX untuk digabungkan." }
        val seenDescriptors = HashSet<String>()
        val mergedClasses = ArrayList<ClassDef>()
        var targetOpcodes = Opcodes.getDefault()

        dexBytesList.forEachIndexed { idx, bytes ->
            val dex = loadDex(bytes)
            if (idx == 0) {
                targetOpcodes = dex.opcodes
            }
            for (cls in dex.classes) {
                if (seenDescriptors.add(cls.type)) {
                    mergedClasses.add(cls)
                }
            }
        }

        val mergedDex = ImmutableDexFile(targetOpcodes, mergedClasses)
        return writeDexToBytes(mergedDex, targetOpcodes)
    }

    private fun loadDex(dexBytes: ByteArray): DexBackedDexFile {
        return DexBackedDexFile.fromInputStream(
            Opcodes.getDefault(),
            java.io.ByteArrayInputStream(dexBytes)
        )
    }

    private fun writeDexToBytes(dexFile: DexFile, opcodes: Opcodes): ByteArray {
        val store = MemoryDataStore()
        DexPool.writeTo(store, dexFile)
        return store.data.copyOf(store.size)
    }
}

data class DexPropertyInfo(
    val magic: String,
    val version: String,
    val actualSizeBytes: Long,
    val headerFileSize: Long,
    val storedChecksumHex: String,
    val computedChecksumHex: String,
    val storedSignatureHex: String,
    val computedSignatureHex: String,
    val isHeaderValid: Boolean,
    val classCount: Int,
    val methodCount: Int,
    val fieldCount: Int,
    val stringCount: Int,
    val typeCount: Int
)
