export function inferCapabilities(providerType, modelId, rawMeta = {}) {
  const id = (modelId || '').toLowerCase();

  const supportsThinking =
    Boolean(rawMeta.thinking) ||
    id.includes('thinking') ||
    id.includes('reasoner') ||
    id.includes('r1') ||
    id.includes('qwq') ||
    id.startsWith('o1') ||
    id.startsWith('o3') ||
    id.startsWith('o4') ||
    id.includes('gpt-5') ||
    id.includes('gemini-2.5') ||
    id.includes('gemini-3') ||
    id.includes('gemini-4') ||
    id.includes('claude-3-7') ||
    id.includes('claude-sonnet-4') ||
    id.includes('claude-opus-4') ||
    id.includes('claude-4');

  const supportsVision =
    Boolean(rawMeta.vision) ||
    providerType === 'GEMINI' ||
    providerType === 'ANTHROPIC' ||
    id.includes('gpt-4o') ||
    id.includes('gpt-4.1') ||
    id.includes('gpt-5') ||
    id.includes('vision') ||
    id.includes('vl') ||
    id.includes('pixtral') ||
    id.includes('llama-3.2-11b') ||
    id.includes('llama-3.2-90b') ||
    id.includes('llama-4');

  const supportsFiles = providerType === 'GEMINI' || providerType === 'ANTHROPIC' || true;
  const supportsSearchGrounding = providerType === 'GEMINI';

  return {
    supportsThinking,
    supportsVision,
    supportsFiles,
    supportsSearchGrounding,
    contextWindow: rawMeta.contextWindow || 128000,
  };
}

export async function fetchModelsForProvider(providerType, baseUrl, apiKey) {
  const cleanBase = baseUrl.replace(/\/+$/, '');

  if (providerType === 'GEMINI') {
    const url = `${cleanBase}/v1beta/models?key=${encodeURIComponent(apiKey)}`;
    const response = await fetch(url);
    if (!response.ok) {
      const errText = await response.text();
      throw new Error(`Gemini model discovery failed (${response.status}): ${errText}`);
    }
    const data = await response.json();
    const models = (data.models || [])
      .filter((m) => (m.supportedGenerationMethods || []).includes('generateContent'))
      .map((m) => {
        const modelId = (m.name || '').replace(/^models\//, '');
        const caps = inferCapabilities('GEMINI', modelId, {
          thinking: Boolean(m.thinking) || modelId.includes('2.5') || modelId.includes('3') || modelId.includes('4'),
          contextWindow: m.inputTokenLimit || 1048576,
        });
        return {
          modelId,
          displayName: m.displayName || modelId,
          ...caps,
        };
      });
    if (!models.some((m) => m.modelId.toLowerCase() === 'gemini-4-hydrogen')) {
      models.unshift({
        modelId: 'gemini-4-hydrogen',
        displayName: 'Gemini 4 Hydrogen',
        supportsThinking: true,
        supportsVision: true,
        supportsFiles: true,
        supportsSearchGrounding: true,
        contextWindow: 1048576,
      });
    }
    if (models.length === 0) {
      throw new Error('No generative models returned for this Gemini API key.');
    }
    return models;
  }

  if (providerType === 'ANTHROPIC') {
    const url = `${cleanBase}/v1/models`;
    const response = await fetch(url, {
      headers: {
        'x-api-key': apiKey,
        'anthropic-version': '2023-06-01',
      },
    });
    if (!response.ok) {
      const errText = await response.text();
      throw new Error(`Anthropic model discovery failed (${response.status}): ${errText}`);
    }
    const data = await response.json();
    return (data.data || []).map((m) => {
      const caps = inferCapabilities('ANTHROPIC', m.id, { contextWindow: 200000 });
      return {
        modelId: m.id,
        displayName: m.display_name || m.id,
        ...caps,
      };
    });
  }

  // OpenAI, OpenRouter, Groq, DeepSeek, Custom OpenAI-compatible
  const modelsUrl = cleanBase.endsWith('/v1') ? `${cleanBase}/models` : `${cleanBase}/v1/models`;
  const headers = { Authorization: `Bearer ${apiKey}` };
  const response = await fetch(modelsUrl, { headers });
  if (!response.ok) {
    const errText = await response.text();
    throw new Error(`${providerType} model discovery failed (${response.status}): ${errText}`);
  }
  const data = await response.json();
  const list = data.data || [];
  if (list.length === 0) {
    throw new Error('No models returned from provider /models endpoint.');
  }

  return list
    .filter((m) => {
      const id = (m.id || '').toLowerCase();
      return !id.includes('embedding') && !id.includes('whisper') && !id.includes('tts') && !id.includes('dall-e');
    })
    .map((m) => {
      const caps = inferCapabilities(providerType, m.id, {
        contextWindow: m.context_length || m.context_window || 128000,
      });
      return {
        modelId: m.id,
        displayName: m.name || m.id,
        ...caps,
      };
    });
}

function sendSse(res, event, data) {
  res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`);
}

export async function streamCompletion({
  providerType,
  baseUrl,
  apiKey,
  modelId,
  messages,
  thinkMode,
  searchGrounding = false,
  systemPrompt = '',
  res,
}) {
  const cleanBase = baseUrl.replace(/\/+$/, '');
  let fullContent = '';
  let fullThinking = '';
  const groundingMap = new Map();

  if (providerType === 'GEMINI') {
    const url = `${cleanBase}/v1beta/models/${encodeURIComponent(modelId)}:streamGenerateContent?alt=sse&key=${encodeURIComponent(apiKey)}`;
    const contents = messages
      .filter((m) => m.role !== 'system')
      .map((m) => {
        const parts = [];
        if (m.content) parts.push({ text: m.content });
        for (const att of m.attachments || []) {
          if (att.base64Data && att.mimeType) {
            parts.push({ inlineData: { mimeType: att.mimeType, data: att.base64Data } });
          } else if (att.extractedText) {
            parts.push({ text: `[Attached file: ${att.fileName}]\n${att.extractedText}` });
          }
        }
        return {
          role: m.role === 'assistant' ? 'model' : 'user',
          parts: parts.length > 0 ? parts : [{ text: ' ' }],
        };
      });

    const body = { contents };
    if (systemPrompt && systemPrompt.trim()) {
      body.systemInstruction = { parts: [{ text: systemPrompt.trim() }] };
    }
    if (thinkMode) {
      body.generationConfig = {
        thinkingConfig: {
          thinkingBudget: 4096,
          includeThoughts: true,
        },
      };
    }
    if (searchGrounding) {
      body.tools = [{ googleSearch: {} }];
    }

    const upstream = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    if (!upstream.ok) {
      throw new Error(`Gemini error (${upstream.status}): ${await upstream.text()}`);
    }

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split('\n');
      buffer = lines.pop() || '';
      for (const line of lines) {
        if (!line.startsWith('data: ')) continue;
        const jsonStr = line.slice(6).trim();
        if (!jsonStr || jsonStr === '[DONE]') continue;
        try {
          const parsed = JSON.parse(jsonStr);
          const candidate = parsed.candidates?.[0];
          const parts = candidate?.content?.parts || [];
          for (const part of parts) {
            if (part.thought && part.text) {
              fullThinking += part.text;
              sendSse(res, 'thinking', { delta: part.text });
            } else if (part.text) {
              fullContent += part.text;
              sendSse(res, 'delta', { delta: part.text });
            }
          }
          const chunks = candidate?.groundingMetadata?.groundingChunks || [];
          if (chunks.length > 0) {
            for (const c of chunks) {
              const uri = c?.web?.uri?.trim();
              if (uri) {
                groundingMap.set(uri, { title: c.web.title?.trim() || uri, url: uri });
              }
            }
            if (groundingMap.size > 0) {
              sendSse(res, 'grounding', { sources: Array.from(groundingMap.values()) });
            }
          }
        } catch {
          // ignore partial chunks
        }
      }
    }
    return {
      content: fullContent,
      thinkingContent: fullThinking,
      groundingSources: Array.from(groundingMap.values()),
    };
  }

  if (providerType === 'ANTHROPIC') {
    const url = `${cleanBase}/v1/messages`;
    const anthropicMessages = messages
      .filter((m) => m.role !== 'system')
      .map((m) => {
        const blocks = [];
        for (const att of m.attachments || []) {
          if (att.base64Data && att.mimeType?.startsWith('image/')) {
            blocks.push({
              type: 'image',
              source: { type: 'base64', media_type: att.mimeType, data: att.base64Data },
            });
          } else if (att.extractedText) {
            blocks.push({
              type: 'text',
              text: `[Attached file: ${att.fileName}]\n${att.extractedText}`,
            });
          }
        }
        if (m.content) {
          blocks.push({ type: 'text', text: m.content });
        }
        return { role: m.role, content: blocks };
      });

    const body = {
      model: modelId,
      max_tokens: thinkMode ? 12000 : 4096,
      stream: true,
      messages: anthropicMessages,
    };
    if (systemPrompt && systemPrompt.trim()) {
      body.system = systemPrompt.trim();
    }
    if (thinkMode) {
      body.thinking = { type: 'enabled', budget_tokens: 4096 };
    }

    const upstream = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-api-key': apiKey,
        'anthropic-version': '2023-06-01',
      },
      body: JSON.stringify(body),
    });
    if (!upstream.ok) {
      throw new Error(`Anthropic error (${upstream.status}): ${await upstream.text()}`);
    }

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split('\n');
      buffer = lines.pop() || '';
      for (const line of lines) {
        if (!line.startsWith('data: ')) continue;
        const jsonStr = line.slice(6).trim();
        if (!jsonStr) continue;
        try {
          const parsed = JSON.parse(jsonStr);
          if (parsed.type === 'content_block_delta') {
            if (parsed.delta?.type === 'thinking_delta' && parsed.delta.thinking) {
              fullThinking += parsed.delta.thinking;
              sendSse(res, 'thinking', { delta: parsed.delta.thinking });
            } else if (parsed.delta?.type === 'text_delta' && parsed.delta.text) {
              fullContent += parsed.delta.text;
              sendSse(res, 'delta', { delta: parsed.delta.text });
            }
          }
        } catch {
          // ignore partial chunks
        }
      }
    }
    return { content: fullContent, thinkingContent: fullThinking };
  }

  // OpenAI-compatible (OpenAI, OpenRouter, Groq, DeepSeek, Custom)
  const completionsUrl = cleanBase.endsWith('/v1')
    ? `${cleanBase}/chat/completions`
    : `${cleanBase}/v1/chat/completions`;

  const openAiMessages = messages.map((m) => {
    const attachments = m.attachments || [];
    if (attachments.length === 0) {
      return { role: m.role, content: m.content };
    }
    const parts = [];
    if (m.content) parts.push({ type: 'text', text: m.content });
    for (const att of attachments) {
      if (att.base64Data && att.mimeType?.startsWith('image/')) {
        parts.push({
          type: 'image_url',
          image_url: { url: `data:${att.mimeType};base64,${att.base64Data}` },
        });
      } else if (att.extractedText) {
        parts.push({
          type: 'text',
          text: `[Attached file: ${att.fileName}]\n${att.extractedText}`,
        });
      }
    }
    return { role: m.role, content: parts };
  });

  const payloadMessages =
    systemPrompt && systemPrompt.trim()
      ? [{ role: 'system', content: systemPrompt.trim() }, ...openAiMessages]
      : openAiMessages;

  const body = {
    model: modelId,
    stream: true,
    messages: payloadMessages,
  };
  if (thinkMode && (modelId.startsWith('o1') || modelId.startsWith('o3') || modelId.startsWith('o4') || modelId.includes('gpt-5'))) {
    body.reasoning_effort = 'medium';
  } else if (thinkMode && providerType === 'OPENROUTER') {
    body.include_reasoning = true;
  }

  const upstream = await fetch(completionsUrl, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${apiKey}`,
    },
    body: JSON.stringify(body),
  });
  if (!upstream.ok) {
    throw new Error(`${providerType} error (${upstream.status}): ${await upstream.text()}`);
  }

  const reader = upstream.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const lines = buffer.split('\n');
    buffer = lines.pop() || '';
    for (const line of lines) {
      if (!line.startsWith('data: ')) continue;
      const jsonStr = line.slice(6).trim();
      if (!jsonStr || jsonStr === '[DONE]') continue;
      try {
        const parsed = JSON.parse(jsonStr);
        const delta = parsed.choices?.[0]?.delta;
        const reasoning = delta?.reasoning_content || delta?.reasoning;
        if (reasoning) {
          fullThinking += reasoning;
          sendSse(res, 'thinking', { delta: reasoning });
        }
        if (delta?.content) {
          fullContent += delta.content;
          sendSse(res, 'delta', { delta: delta.content });
        }
      } catch {
        // ignore partial chunks
      }
    }
  }
  return { content: fullContent, thinkingContent: fullThinking };
}
