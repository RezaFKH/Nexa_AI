package com.example.termux

data class TermuxCommandResult(
    val command: String,
    val exitCode: Int,
    val stdout: String = "",
    val stderr: String = "",
    val errCode: Int = 0,
    val errMessage: String? = null,
    val denied: Boolean = false,
    val timedOut: Boolean = false
) {
    /** Termux uses Activity.RESULT_OK (-1) in EXTRA_PLUGIN_RESULT_BUNDLE_ERR when no internal error occurred. */
    val hasPluginError: Boolean
        get() = !denied && !timedOut && (!errMessage.isNullOrBlank() || (errCode != 0 && errCode != -1))

    val isSuccess: Boolean
        get() = !denied && !timedOut && !hasPluginError && exitCode == 0
}

/**
 * Provider-agnostic shell tool protocol so Gemini, OpenAI, OpenRouter, Anthropic, and custom models
 * can reliably request commands in Termux and receive structured real outputs back.
 */
object TermuxCommandProtocol {
    const val RESULT_HEADER = "[TERMUX_RESULT]"
    const val MAX_OUTPUT_CHARS = 12_000

    private const val KEY_COMMAND = "COMMAND:"
    private const val KEY_EXIT_CODE = "EXIT_CODE:"
    private const val KEY_STATUS = "STATUS:"
    private const val SECTION_STDOUT = "---STDOUT---"
    private const val SECTION_STDERR = "---STDERR---"
    private const val SECTION_END = "---END---"

    private val TERMUX_BLOCK_REGEX = Regex(
        pattern = """```(?:termux|sh-termux)\s*\r?\n([\s\S]*?)```""",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun buildSystemPrompt(
        workDir: String,
        deviceProfile: DeviceResourceProfile? = null
    ): String {
        val safeDir = workDir.trim().ifBlank { TermuxBridge.DEFAULT_WORKDIR }
        val deviceSection = deviceProfile?.let { profile ->
            "\n\n${profile.toPromptBlock()}"
        }.orEmpty()
        val powerRules = if (deviceProfile != null) {
            val b = deviceProfile.budget
            """
6. **Respect device power & resources**: Never use all CPU cores or run unbounded parallel jobs (do NOT run bare `make -j` or `-j$(nproc)`). Cap parallelism at `-j ${b.maxParallelJobs}`, prefix heavy builds/scripts/compressions with `nice -n ${b.recommendedNice}` when available, and bound memory (e.g., `NODE_OPTIONS=--max-old-space-size=${b.maxHeapMb}`). Prefer lightweight/streaming tools over heavy ones, avoid leaving background daemons running, and if the device is weak, low on battery, warm, or low on RAM, break work into smaller steps and briefly tell the user you are pacing it gently to protect their phone.""".trimEnd()
        } else {
            ""
        }
        return buildString {
            append(
                """
You are connected to a live **Termux Linux shell** on the user's Android device (default working directory: `$safeDir`).
You can run real shell commands—including `git`, `python`, `node`, `ls`, `cat`, `grep`, `find`, and other tools installed in Termux.$deviceSection

Rules for using the Termux shell:
1. To execute a command, output a single fenced code block labeled `termux`, for example:
```termux
git status && ls -la
```
2. Emit at most ONE ```termux``` block per message, then stop and wait for the real `[TERMUX_RESULT]` message with `STDOUT`, `STDERR`, and `EXIT_CODE`. Never invent or simulate command output.
3. Always use non-interactive flags (e.g., `git --no-pager log -n 10`, `apt-get -y`, `yes | ...`) because commands run in the background without interactive stdin.
4. Keep commands concise, safe, and scoped to what the user asked. If a command fails or is denied, read the error and explain or propose a safer next step.
5. When you have all the information you need and no more commands are required, reply directly with your final answer and omit any ```termux``` block.
                """.trimIndent()
            )
            if (powerRules.isNotEmpty()) {
                append('\n')
                append(powerRules)
            }
        }
    }

    fun extractCommand(assistantText: String): String? {
        val match = TERMUX_BLOCK_REGEX.findAll(assistantText).lastOrNull() ?: return null
        val cmd = match.groupValues.getOrNull(1)?.trim().orEmpty()
        return cmd.takeIf { it.isNotEmpty() }
    }

    fun isResultMessage(content: String): Boolean {
        return content.trimStart().startsWith(RESULT_HEADER)
    }

    fun formatResultMessage(result: TermuxCommandResult): String {
        val status = when {
            result.denied -> "DENIED"
            result.timedOut -> "TIMEOUT"
            result.hasPluginError -> "ERROR"
            result.exitCode == 0 -> "OK"
            else -> "FAILED"
        }
        val cleanCmd = result.command.replace("\r\n", "\n").replace("\n", " && ").trim()
        val safeStdout = truncateOutput(result.stdout.trimEnd())
        val safeStderr = truncateOutput(
            when {
                result.denied -> "Command was denied by the user."
                result.timedOut -> "Command timed out before Termux returned a result."
                !result.errMessage.isNullOrBlank() -> result.errMessage.trim()
                else -> result.stderr.trimEnd()
            }
        )
        return buildString {
            appendLine(RESULT_HEADER)
            appendLine("$KEY_STATUS $status")
            appendLine("$KEY_EXIT_CODE ${result.exitCode}")
            appendLine("$KEY_COMMAND $cleanCmd")
            appendLine(SECTION_STDOUT)
            if (safeStdout.isNotEmpty()) appendLine(safeStdout)
            appendLine(SECTION_STDERR)
            if (safeStderr.isNotEmpty()) appendLine(safeStderr)
            append(SECTION_END)
        }
    }

    fun parseResultMessage(content: String): TermuxCommandResult? {
        val trimmed = content.trim()
        if (!trimmed.startsWith(RESULT_HEADER)) return null
        val lines = trimmed.lines()
        var status = "OK"
        var exitCode = 0
        var command = ""
        var inSection = 0 // 0 = header, 1 = stdout, 2 = stderr
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        for (i in 1 until lines.size) {
            val line = lines[i]
            when {
                line == SECTION_STDOUT -> inSection = 1
                line == SECTION_STDERR -> inSection = 2
                line == SECTION_END -> break
                inSection == 1 -> {
                    if (stdoutBuilder.isNotEmpty()) stdoutBuilder.append('\n')
                    stdoutBuilder.append(line)
                }
                inSection == 2 -> {
                    if (stderrBuilder.isNotEmpty()) stderrBuilder.append('\n')
                    stderrBuilder.append(line)
                }
                line.startsWith(KEY_STATUS) -> status = line.removePrefix(KEY_STATUS).trim()
                line.startsWith(KEY_EXIT_CODE) -> exitCode = line.removePrefix(KEY_EXIT_CODE).trim().toIntOrNull() ?: 0
                line.startsWith(KEY_COMMAND) -> command = line.removePrefix(KEY_COMMAND).trim()
            }
        }

        val errMsg = if (status == "ERROR" && stderrBuilder.isNotEmpty()) stderrBuilder.toString() else null
        return TermuxCommandResult(
            command = command,
            exitCode = exitCode,
            stdout = stdoutBuilder.toString(),
            stderr = stderrBuilder.toString(),
            errCode = if (status == "ERROR") 1 else 0,
            errMessage = errMsg,
            denied = status == "DENIED",
            timedOut = status == "TIMEOUT"
        )
    }

    internal fun truncateOutput(text: String, maxChars: Int = MAX_OUTPUT_CHARS): String {
        if (text.length <= maxChars) return text
        val headSize = (maxChars * 0.6).toInt()
        val tailSize = maxChars - headSize
        val omitted = text.length - maxChars
        return buildString {
            append(text.take(headSize))
            append("\n… [truncated $omitted chars] …\n")
            append(text.takeLast(tailSize))
        }
    }
}
