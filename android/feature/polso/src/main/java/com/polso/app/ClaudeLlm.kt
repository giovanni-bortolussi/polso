package com.polso.app

import com.polso.ui.*

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.Tool
import com.anthropic.models.messages.ToolResultBlockParam
import com.polso.core.Llm
import com.polso.core.Msg
import com.polso.core.Part
import com.polso.core.Reply
import com.polso.core.ToolDef
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration

/**
 * The bridge between Polso's coach and Claude: turns Polso's plain picture of a conversation into a request,
 * and Claude's answer back into text and tool requests.
 *
 * Claude's own turns are sent back exactly as they came ([Msg.raw]), because they may hold thinking that must not be changed.
 * The instructions (which hold the data dictionary and the summary) are marked for Claude's cache, so the follow-up
 * requests of one answer, and questions asked soon after, cost about a tenth for that part.
 */
class ClaudeLlm(key: String, private val model: String, workspace: String = "", baseUrl: String? = null, private val maxTokens: Long = 16000) : Llm, AutoCloseable {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(key).timeout(Duration.ofSeconds(120)).apply {
        if (workspace.isNotEmpty()) putHeader("anthropic-workspace-id", workspace)
        baseUrl?.let { baseUrl(it) }
    }.build()

    override fun send(system: String, messages: List<Msg>, tools: List<ToolDef>): Reply {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(maxTokens)
            .systemOfTextBlockParams(listOf(TextBlockParam.builder().text(system).cacheControl(CacheControlEphemeral.builder().build()).build()))
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
            .apply {
                tools.forEach { addTool(tool(it)) }
                messages.forEach { m ->
                    val raw = m.raw
                    when {
                        !m.fromPerson && raw is Message -> addMessage(raw)
                        !m.fromPerson -> addAssistantMessage(m.parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text })
                        m.parts.all { it is Part.Text } -> addUserMessage(m.parts.joinToString("\n\n") { (it as Part.Text).text })
                        else -> addUserMessageOfContentBlockParams(m.parts.mapNotNull { p ->
                            when (p) {
                                is Part.Text -> ContentBlockParam.ofText(TextBlockParam.builder().text(p.text).build())
                                is Part.ToolResult -> ContentBlockParam.ofToolResult(ToolResultBlockParam.builder().toolUseId(p.id).content(p.text).isError(p.error).build())
                                is Part.ToolUse -> null
                            }
                        })
                    }
                }
            }
            .build()
        val r = client.messages().create(params)
        val parts = r.content().mapNotNull { b ->
            when {
                b.isText() -> Part.Text(b.asText().text())
                b.isToolUse() -> b.asToolUse().let { Part.ToolUse(it.id(), it.name(), json(it._input()) as? JSONObject ?: JSONObject()) }
                else -> null // thinking stays inside the raw message
            }
        }
        val u = r.usage()
        return Reply(parts, r.stopReason().map { it.asString() }.orElse("end_turn"), r, u.inputTokens(), u.outputTokens(),
            u.cacheReadInputTokens().orElse(0L), u.cacheCreationInputTokens().orElse(0L))
    }

    private fun tool(t: ToolDef): Tool {
        val s = t.schema
        val schema = Tool.InputSchema.builder()
            .properties(JsonValue.from(plain(s.optJSONObject("properties") ?: JSONObject())))
            .required(s.optJSONArray("required")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList())
            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
            .build()
        return Tool.builder().name(t.name).description(t.description).inputSchema(schema).build()
    }

    override fun close() = client.close()

    companion object {
        /** org.json to plain maps and lists, which the Claude library can send. */
        fun plain(v: Any?): Any? = when (v) {
            is JSONObject -> LinkedHashMap<String, Any?>().also { m -> v.keys().forEach { k -> m[k] = plain(v.get(k)) } }
            is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
            JSONObject.NULL -> null
            else -> v
        }

        /** The Claude library's JSON to org.json. */
        fun json(v: JsonValue): Any? = v.accept(object : JsonValue.Visitor<Any?> {
            override fun visitNull(): Any? = JSONObject.NULL
            override fun visitMissing(): Any? = JSONObject.NULL
            override fun visitBoolean(value: Boolean): Any? = value
            override fun visitNumber(value: Number): Any? = value
            override fun visitString(value: String): Any? = value
            override fun visitArray(values: List<JsonValue>): Any? = JSONArray().also { a -> values.forEach { a.put(json(it)) } }
            override fun visitObject(values: Map<String, JsonValue>): Any? = JSONObject().also { o -> values.forEach { (k, x) -> o.put(k, json(x)) } }
        })
    }
}
