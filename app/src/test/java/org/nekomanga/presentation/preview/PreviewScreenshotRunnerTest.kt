package org.nekomanga.presentation.preview

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.lang.reflect.Method
import java.lang.reflect.Modifier as JavaModifier
import java.net.JarURLConnection
import java.net.URI
import java.util.jar.JarFile
import kotlin.math.roundToInt
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Renders Compose `@Preview` functions from `app/src/main` to PNG files using Robolectric.
 *
 * Skips automatically during normal `./gradlew testDebugUnitTest` runs. Run via: `./gradlew
 * capturePreviewScreenshots -PpreviewFilter=<ClassOrMethod> -PpreviewPhase=<before|after>`
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewScreenshotRunnerTest {

    @Test
    fun capturePreviews() {
        assumeTrue(
            "Run via ./gradlew capturePreviewScreenshots",
            System.getProperty(PROP_CAPTURE).toBoolean(),
        )

        val rawFilter = System.getProperty(PROP_FILTER).orEmpty().trim()
        val filters = rawFilter.split(',').map { it.trim() }.filter { it.isNotEmpty() }

        val phase = System.getProperty(PROP_PHASE).orEmpty().ifBlank { "after" }
        val outDirPath =
            System.getProperty(PROP_OUT_DIR).orEmpty().ifBlank {
                "build/preview-screenshots/$phase"
            }
        val maxParams = System.getProperty(PROP_MAX_PARAMS)?.toIntOrNull() ?: DEFAULT_MAX_PARAMS

        val outDir = File(outDirPath).apply { mkdirs() }
        val discovered = discoverPreviews(filters)

        require(discovered.isNotEmpty()) {
            "No @Preview functions matched filter '$rawFilter'"
        }

        val capturedPaths = mutableListOf<String>()

        for (target in discovered) {
            if (target.parameterSpec == null) {
                val file =
                    renderPreviewToPng(target, param = null, paramIndex = null, outDir = outDir)
                capturedPaths += file.absolutePath
            } else {
                val paramValues = resolvePreviewParameters(target, maxParams)
                paramValues.forEachIndexed { index, param ->
                    val file =
                        renderPreviewToPng(
                            target,
                            param = param,
                            paramIndex = index,
                            outDir = outDir,
                        )
                    capturedPaths += file.absolutePath
                }
            }
        }

        File(outDir, "index.txt").writeText(capturedPaths.joinToString(separator = "\n") + "\n")
        println(
            "PREVIEW_CAPTURE_SUMMARY phase=$phase count=${capturedPaths.size} dir=${outDir.absolutePath}",
        )
    }

    private fun discoverPreviews(filters: List<String>): List<PreviewTarget> {
        val anchorResource = "org/nekomanga/App.class"
        val classLoader =
            checkNotNull(Thread.currentThread().contextClassLoader) {
                "Context classloader is unavailable"
            }
        val url =
            checkNotNull(classLoader.getResource(anchorResource)) {
                "Could not locate compiled app classes via $anchorResource"
            }

        val targets = mutableListOf<PreviewTarget>()
        when (url.protocol) {
            "file" -> {
                val classFile = File(URI(url.toString()))
                var root = classFile
                repeat(anchorResource.count { it == '/' } + 1) {
                    root =
                        checkNotNull(root.parentFile) {
                            "Unexpected classes root hierarchy for $classFile"
                        }
                }
                root
                    .walkTopDown()
                    .filter { it.isFile && it.extension == "class" }
                    .sortedBy { it.path }
                    .forEach { file ->
                        file.inputStream().use { input ->
                            collectPreviewsFromClassStream(input, filters, targets)
                        }
                    }
            }
            "jar" -> {
                val jarConnection = url.openConnection() as JarURLConnection
                val jarFilePath = File(jarConnection.jarFileURL.toURI())
                JarFile(jarFilePath).use { jar ->
                    jar.entries()
                        .asSequence()
                        .filter { !it.isDirectory && it.name.endsWith(".class") }
                        .sortedBy { it.name }
                        .forEach { entry ->
                            jar.getInputStream(entry).use { input ->
                                collectPreviewsFromClassStream(input, filters, targets)
                            }
                        }
                }
            }
            else -> error("Unsupported classpath URL protocol '${url.protocol}' for $url")
        }

        return targets
    }

    private fun collectPreviewsFromClassStream(
        input: InputStream,
        filters: List<String>,
        targets: MutableList<PreviewTarget>,
    ) {
        val classNode = ClassNode()
        ClassReader(input).accept(classNode, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG)

        val className = classNode.name.replace('/', '.')
        val simpleClassName = className.substringAfterLast('.')

        for (method in classNode.methods) {
            val previewAnnotations = extractPreviewAnnotations(method)
            if (previewAnnotations.isEmpty()) continue

            if (filters.isNotEmpty()) {
                val searchable = "$className.${method.name}"
                val matches = filters.any { token ->
                    searchable.contains(token, ignoreCase = true)
                }
                if (!matches) continue
            }

            val paramSpec = extractPreviewParameter(method)
            previewAnnotations.forEachIndexed { annIndex, spec ->
                targets +=
                    PreviewTarget(
                        className = className,
                        simpleClassName = simpleClassName,
                        methodName = method.name,
                        descriptor = method.desc,
                        previewSpec = spec,
                        previewIndex = if (previewAnnotations.size > 1) annIndex else null,
                        parameterSpec = paramSpec,
                    )
            }
        }
    }

    private fun extractPreviewAnnotations(method: MethodNode): List<PreviewSpec> {
        val allAnnotations =
            (method.invisibleAnnotations.orEmpty() + method.visibleAnnotations.orEmpty())
        val specs = mutableListOf<PreviewSpec>()

        for (ann in allAnnotations) {
            when (ann.desc) {
                PREVIEW_ANNOTATION_DESC -> specs += parsePreviewSpec(ann)
                PREVIEW_CONTAINER_DESC -> {
                    val values = ann.values ?: continue
                    for (i in values.indices step 2) {
                        if (values[i] == "value") {
                            @Suppress("UNCHECKED_CAST")
                            val nested = values[i + 1] as? List<AnnotationNode> ?: continue
                            nested.forEach { specs += parsePreviewSpec(it) }
                        }
                    }
                }
            }
        }
        return specs
    }

    private fun parsePreviewSpec(ann: AnnotationNode): PreviewSpec {
        var name = ""
        var widthDp = -1
        var heightDp = -1
        var showBackground = false
        var backgroundColor = 0L
        var uiMode = 0
        var fontScale = 1f

        val values = ann.values.orEmpty()
        for (i in values.indices step 2) {
            val key = values[i] as? String ?: continue
            val value = values.getOrNull(i + 1)
            when (key) {
                "name" -> name = value as? String ?: ""
                "widthDp" -> widthDp = (value as? Number)?.toInt() ?: -1
                "heightDp" -> heightDp = (value as? Number)?.toInt() ?: -1
                "showBackground" -> showBackground = value as? Boolean ?: false
                "backgroundColor" -> backgroundColor = (value as? Number)?.toLong() ?: 0L
                "uiMode" -> uiMode = (value as? Number)?.toInt() ?: 0
                "fontScale" -> fontScale = (value as? Number)?.toFloat() ?: 1f
            }
        }

        return PreviewSpec(
            name = name,
            widthDp = widthDp,
            heightDp = heightDp,
            showBackground = showBackground,
            backgroundColor = backgroundColor,
            uiMode = uiMode,
            fontScale = fontScale,
        )
    }

    private fun extractPreviewParameter(method: MethodNode): PreviewParameterSpec? {
        val paramLists =
            listOfNotNull(method.visibleParameterAnnotations, method.invisibleParameterAnnotations)

        for (array in paramLists) {
            array.forEachIndexed { paramIndex, annotations ->
                val ann =
                    annotations?.firstOrNull { it.desc == PREVIEW_PARAMETER_DESC }
                        ?: return@forEachIndexed
                var providerClassName: String? = null
                var limit = Int.MAX_VALUE
                val values = ann.values.orEmpty()
                for (i in values.indices step 2) {
                    val key = values[i] as? String ?: continue
                    val value = values.getOrNull(i + 1)
                    when (key) {
                        "provider" -> providerClassName = (value as? Type)?.className
                        "limit" -> limit = (value as? Number)?.toInt() ?: Int.MAX_VALUE
                    }
                }
                if (providerClassName != null) {
                    return PreviewParameterSpec(
                        parameterIndex = paramIndex,
                        providerClassName = providerClassName,
                        limit = limit,
                    )
                }
            }
        }
        return null
    }

    private fun resolvePreviewParameters(target: PreviewTarget, maxParams: Int): List<Any?> {
        val spec = target.parameterSpec ?: return emptyList()
        val providerClass = Class.forName(spec.providerClassName)
        val constructor = providerClass.getDeclaredConstructor().apply { isAccessible = true }
        val provider = constructor.newInstance() as PreviewParameterProvider<*>
        val effectiveLimit =
            when {
                maxParams > 0 -> minOf(spec.limit, maxParams)
                else -> spec.limit
            }
        return provider.values.take(effectiveLimit).toList()
    }

    private fun renderPreviewToPng(
        target: PreviewTarget,
        param: Any?,
        paramIndex: Int?,
        outDir: File,
    ): File {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity = controller.setup().get()
        var composeView: ComposeView? = null
        var bitmap: Bitmap? = null

        try {
            val resources = activity.resources
            val density = resources.displayMetrics.density

            val isNight =
                (target.previewSpec.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            if (isNight || target.previewSpec.fontScale != 1f) {
                val config = Configuration(resources.configuration)
                if (isNight) {
                    config.uiMode =
                        (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            Configuration.UI_MODE_NIGHT_YES
                }
                if (target.previewSpec.fontScale != 1f) {
                    config.fontScale = target.previewSpec.fontScale
                }
                @Suppress("DEPRECATION")
                resources.updateConfiguration(config, resources.displayMetrics)
            }

            val widthDp =
                if (target.previewSpec.widthDp > 0) target.previewSpec.widthDp else DEFAULT_WIDTH_DP
            val widthPx = (widthDp * density).roundToInt().coerceAtLeast(1)
            val fixedHeightPx =
                if (target.previewSpec.heightDp > 0) {
                    (target.previewSpec.heightDp * density).roundToInt().coerceAtLeast(1)
                } else {
                    null
                }
            val maxHeightPx = (MAX_WRAP_HEIGHT_DP * density).roundToInt()

            val method = resolveReflectiveMethod(target)
            val view =
                ComposeView(activity).also {
                    it.layoutParams =
                        ViewGroup.LayoutParams(
                            widthPx,
                            fixedHeightPx ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    composeView = it
                }

            view.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    PreviewContentHost(
                        spec = target.previewSpec,
                        method = method,
                        param = param,
                        paramIndex = target.parameterSpec?.parameterIndex,
                    )
                }
            }

            activity.setContentView(view)
            pumpMainLooperFrames()

            val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
            val heightSpec =
                if (fixedHeightPx != null) {
                    View.MeasureSpec.makeMeasureSpec(fixedHeightPx, View.MeasureSpec.EXACTLY)
                } else {
                    View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
                }

            view.measure(widthSpec, heightSpec)
            val measuredWidth = view.measuredWidth.coerceAtLeast(1)
            val measuredHeight = view.measuredHeight.coerceAtLeast(1)
            view.layout(0, 0, measuredWidth, measuredHeight)
            pumpMainLooperFrames()

            // Re-measure once after first composition/layout pass so Lazy/dynamic content settles.
            view.measure(widthSpec, heightSpec)
            val finalWidth = view.measuredWidth.coerceAtLeast(1)
            val finalHeight = view.measuredHeight.coerceAtLeast(1)
            view.layout(0, 0, finalWidth, finalHeight)
            pumpMainLooperFrames()

            val rendered =
                Bitmap.createBitmap(finalWidth, finalHeight, Bitmap.Config.ARGB_8888).also {
                    bitmap = it
                }
            val canvas = Canvas(rendered)
            canvas.drawColor(resolveCanvasBackgroundColor(target.previewSpec))
            view.draw(canvas)

            val fileName = buildOutputFileName(target, param, paramIndex)
            val outputFile = File(outDir, fileName)
            FileOutputStream(outputFile).use { stream ->
                rendered.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }

            println("CAPTURED: ${outputFile.absolutePath} (${finalWidth}x${finalHeight})")
            System.out.flush()
            return outputFile
        } finally {
            bitmap?.recycle()
            composeView?.let { view ->
                view.disposeComposition()
                (view.parent as? ViewGroup)?.removeView(view)
            }
            controller.pause().stop().destroy()
        }
    }

    /**
     * Drains currently queued UI thread tasks in a bounded loop instead of calling
     * `idleMainLooper()`, which hangs forever on composables with infinite animations.
     */
    private fun pumpMainLooperFrames(maxTasks: Int = 64) {
        val mainLooper = ShadowLooper.shadowMainLooper()
        repeat(maxTasks) {
            if (mainLooper.isIdle) return
            mainLooper.runOneTask()
        }
    }

    @Composable
    private fun PreviewContentHost(
        spec: PreviewSpec,
        method: Method,
        param: Any?,
        paramIndex: Int?,
    ) {
        val bgModifier =
            if (spec.showBackground) {
                val bgColor =
                    if (spec.backgroundColor != 0L) {
                        ComposeColor(spec.backgroundColor)
                    } else {
                        ComposeColor.White
                    }
                Modifier.background(bgColor)
            } else {
                Modifier
            }

        Box(modifier = bgModifier) {
            invokeComposablePreview(method = method, param = param, paramIndex = paramIndex)
        }
    }

    @Composable
    private fun invokeComposablePreview(method: Method, param: Any?, paramIndex: Int?) {
        val composer = currentComposer
        val paramTypes = method.parameterTypes
        val composerIdx =
            paramTypes
                .indexOfFirst { it.name == COMPOSER_CLASS_NAME }
                .also { idx ->
                    check(idx >= 0) {
                        "Method ${method.declaringClass.name}.${method.name} is not @Composable"
                    }
                }

        val args = arrayOfNulls<Any?>(paramTypes.size)
        for (p in 0 until composerIdx) {
            args[p] =
                if (p == paramIndex) {
                    param
                } else {
                    defaultValueForType(paramTypes[p])
                }
        }
        args[composerIdx] = composer

        // Compose emits one `$changed` Int per 10 user parameters (minimum 1), followed by
        // optional `$default` bitmask Ints when the composable declares default parameter values.
        val changedParamCount = if (composerIdx == 0) 1 else (composerIdx + 9) / 10
        val defaultStartIdx = composerIdx + 1 + changedParamCount
        for (i in (composerIdx + 1) until minOf(defaultStartIdx, paramTypes.size)) {
            args[i] = 0
        }
        if (paramTypes.size > defaultStartIdx) {
            val defaultMaskCount = paramTypes.size - defaultStartIdx
            val defaultMasks = IntArray(defaultMaskCount)
            for (p in 0 until composerIdx) {
                if (p != paramIndex) {
                    val maskIdx = p / 32
                    if (maskIdx < defaultMaskCount) {
                        defaultMasks[maskIdx] = defaultMasks[maskIdx] or (1 shl (p % 32))
                    }
                }
            }
            for (m in 0 until defaultMaskCount) {
                args[defaultStartIdx + m] = defaultMasks[m]
            }
        }

        val receiver =
            if (JavaModifier.isStatic(method.modifiers)) {
                null
            } else {
                method.declaringClass
                    .getDeclaredConstructor()
                    .apply { isAccessible = true }
                    .newInstance()
            }
        method.invoke(receiver, *args)
    }

    private fun defaultValueForType(type: Class<*>): Any? {
        return when (type) {
            Boolean::class.javaPrimitiveType -> false
            Byte::class.javaPrimitiveType -> 0.toByte()
            Short::class.javaPrimitiveType -> 0.toShort()
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            Char::class.javaPrimitiveType -> '\u0000'
            else -> null
        }
    }

    private fun resolveReflectiveMethod(target: PreviewTarget): Method {
        val clazz = Class.forName(target.className)
        val matches =
            clazz.declaredMethods.filter { method ->
                method.name == target.methodName &&
                    Type.getMethodDescriptor(method) == target.descriptor
            }
        val method =
            matches.firstOrNull()
                ?: error(
                    "Could not resolve method ${target.className}.${target.methodName}${target.descriptor}",
                )
        method.isAccessible = true
        return method
    }

    private fun resolveCanvasBackgroundColor(spec: PreviewSpec): Int {
        if (spec.showBackground && spec.backgroundColor != 0L) {
            return spec.backgroundColor.toInt()
        }
        return Color.WHITE
    }

    private fun buildOutputFileName(target: PreviewTarget, param: Any?, paramIndex: Int?): String {
        val parts = mutableListOf(target.simpleClassName.removeSuffix("Kt"), target.methodName)
        if (target.previewSpec.name.isNotBlank()) {
            parts += sanitizeFileToken(target.previewSpec.name)
        } else if (target.previewIndex != null) {
            parts += "preview${target.previewIndex}"
        }
        if (paramIndex != null) {
            val label = extractParamLabel(param)
            parts +=
                if (label.isNotBlank()) "${paramIndex}_${sanitizeFileToken(label)}"
                else "param$paramIndex"
        }
        return parts.joinToString("__") + ".png"
    }

    private fun extractParamLabel(param: Any?): String {
        if (param == null) return ""
        val displayNameMethod =
            param.javaClass.methods.firstOrNull {
                it.name == "getDisplayName" && it.parameterCount == 0
            }
        val displayName = displayNameMethod?.invoke(param) as? String
        if (!displayName.isNullOrBlank()) return displayName
        return param.toString().take(32)
    }

    private fun sanitizeFileToken(raw: String): String {
        return raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
    }

    private data class PreviewSpec(
        val name: String,
        val widthDp: Int,
        val heightDp: Int,
        val showBackground: Boolean,
        val backgroundColor: Long,
        val uiMode: Int,
        val fontScale: Float,
    )

    private data class PreviewParameterSpec(
        val parameterIndex: Int,
        val providerClassName: String,
        val limit: Int,
    )

    private data class PreviewTarget(
        val className: String,
        val simpleClassName: String,
        val methodName: String,
        val descriptor: String,
        val previewSpec: PreviewSpec,
        val previewIndex: Int?,
        val parameterSpec: PreviewParameterSpec?,
    )

    companion object {
        private const val PROP_CAPTURE = "neko.preview.capture"
        private const val PROP_FILTER = "neko.preview.filter"
        private const val PROP_PHASE = "neko.preview.phase"
        private const val PROP_OUT_DIR = "neko.preview.outDir"
        private const val PROP_MAX_PARAMS = "neko.preview.maxParams"

        private const val PREVIEW_ANNOTATION_DESC = "Landroidx/compose/ui/tooling/preview/Preview;"
        private const val PREVIEW_CONTAINER_DESC =
            "Landroidx/compose/ui/tooling/preview/Preview\$Container;"
        private const val PREVIEW_PARAMETER_DESC =
            "Landroidx/compose/ui/tooling/preview/PreviewParameter;"
        private const val COMPOSER_CLASS_NAME = "androidx.compose.runtime.Composer"

        private const val DEFAULT_WIDTH_DP = 412
        private const val MAX_WRAP_HEIGHT_DP = 2400
        private const val DEFAULT_MAX_PARAMS = 2
    }
}
