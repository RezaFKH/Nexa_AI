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

function extractModelContextWindow(rawModel = {}, providerType = 'OPENAI', modelId = '') {
  const candidates = [
    rawModel.inputTokenLimit,
    rawModel.input_token_limit,
    rawModel.max_input_tokens,
    rawModel.max_prompt_tokens,
    rawModel.context_length,
    rawModel.context_window,
    rawModel.max_context_length,
    rawModel.max_model_len,
    rawModel.n_ctx,
    rawModel.top_provider?.context_length,
    rawModel.top_provider?.max_input_tokens,
    rawModel.limits?.max_input_tokens,
    rawModel.limits?.context_length,
    rawModel.architecture?.context_length,
  ];
  for (const val of candidates) {
    const num = Number(val);
    if (Number.isFinite(num) && num > 0) return Math.floor(num);
  }
  const lower = (modelId || '').toLowerCase();
  if (providerType === 'GEMINI' || lower.includes('gemini-')) return 1048576;
  if (providerType === 'ANTHROPIC' || lower.includes('claude')) return 200000;
  if (lower.includes('gpt-4.1')) return 1047576;
  if (lower.includes('gpt-6') || lower.includes('gpt6') || lower.includes('gpt-5') || lower.includes('gpt5')) return 400000;
  if (lower.startsWith('o1') || lower.startsWith('o3') || lower.startsWith('o4')) return 200000;
  if (lower.includes('grok-4')) return 256000;
  if (lower.includes('grok-3')) return 131072;
  return 128000;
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
          contextWindow: extractModelContextWindow(m, 'GEMINI', modelId),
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
      const caps = inferCapabilities('ANTHROPIC', m.id, {
        contextWindow: extractModelContextWindow(m, 'ANTHROPIC', m.id),
      });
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
        contextWindow: extractModelContextWindow(m, providerType, m.id),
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

function estimateTextTokens(text = '') {
  if (!text) return 0;
  let ascii = 0;
  let nonAscii = 0;
  for (let i = 0; i < text.length; i++) {
    if (text.charCodeAt(i) <= 127) ascii++;
    else nonAscii++;
  }
  return Math.max(1, Math.ceil(ascii / 4 + nonAscii / 2));
}

function takeUpToTokens(text = '', maxTokens = 0) {
  if (!text || maxTokens <= 0) return '';
  if (estimateTextTokens(text) <= maxTokens) return text;
  let units = 0;
  let end = 0;
  for (let i = 0; i < text.length; i++) {
    const step = text.charCodeAt(i) <= 127 ? 0.25 : 0.5;
    if (units + step > maxTokens) break;
    units += step;
    end = i + 1;
  }
  return text.slice(0, end).trimEnd();
}

function fitMessagesToMaxInput(messages = [], maxInputTokens = 128000, systemPrompt = '') {
  const budget = Math.max(1024, Number(maxInputTokens) || 128000);
  const sysCost = systemPrompt ? estimateTextTokens(systemPrompt) + 4 : 0;
  let remaining = Math.max(256, budget - sysCost);
  if (messages.length === 0) return [];
  const last = messages[messages.length - 1];
  const fittedLast = {
    ...last,
    attachments: (last.attachments || []).map((att) => {
      if (!att.extractedText) return att;
      const attTokens = estimateTextTokens(att.extractedText) + 16;
      if (attTokens + estimateTextTokens(last.content || '') <= remaining) return att;
      const textBudget = Math.max(64, remaining - estimateTextTokens(last.content || '') - 40);
      const notice = `\n...[Input trimmed to model maximum of ${budget} tokens]`;
      return {
        ...att,
        extractedText: takeUpToTokens(att.extractedText, textBudget) + notice,
      };
    }),
  };
  let lastUsed = 4 + estimateTextTokens(fittedLast.content || '');
  for (const att of fittedLast.attachments) {
    lastUsed += att.extractedText ? estimateTextTokens(att.extractedText) + 8 : 258;
  }
  remaining = Math.max(0, remaining - lastUsed);

  const older = [];
  for (let i = messages.length - 2; i >= 0; i--) {
    const m = messages[i];
    const cost = 4 + estimateTextTokens(m.content || '');
    if (cost > remaining) break;
    older.push(m);
    remaining -= cost;
  }
  return [...older.reverse(), fittedLast];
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
  maxInputTokens = 128000,
  res,
}) {
  const cleanBase = baseUrl.replace(/\/+$/, '');
  const fittedMessages = fitMessagesToMaxInput(messages, maxInputTokens, systemPrompt);
  let fullContent = '';
  let fullThinking = '';
  const groundingMap = new Map();

  if (providerType === 'GEMINI') {
    const url = `${cleanBase}/v1beta/models/${encodeURIComponent(modelId)}:streamGenerateContent?alt=sse&key=${encodeURIComponent(apiKey)}`;
    const contents = fittedMessages
      .filter((m) => m.role !== 'system')
      .map((m) => {
        const parts = [];
        if (m.content) parts.push({ text: m.content });
        for (const att of m.attachments || []) {
          const canInline = att.base64Data && att.mimeType && (att.mimeType !== 'application/pdf' || att.base64Data.length <= 19500000);
          if (canInline) {
            parts.push({ inlineData: { mimeType: att.mimeType, data: att.base64Data } });
          } else if (att.extractedText) {
            parts.push({ text: `[Attached file: ${att.fileName}]\n${att.extractedText}` });
          } else if (Array.isArray(att.pageImagesBase64) && att.pageImagesBase64.length > 0) {
            parts.push({ text: `[Attached PDF pages for ${att.fileName}]` });
            for (const pageB64 of att.pageImagesBase64) {
              parts.push({ inlineData: { mimeType: 'image/jpeg', data: pageB64 } });
            }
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
    const anthropicMessages = fittedMessages
      .filter((m) => m.role !== 'system')
      .map((m) => {
        const blocks = [];
        for (const att of m.attachments || []) {
          if (att.base64Data && att.mimeType?.startsWith('image/')) {
            blocks.push({
              type: 'image',
              source: { type: 'base64', media_type: att.mimeType, data: att.base64Data },
            });
          } else if (att.mimeType === 'application/pdf' && att.base64Data && att.base64Data.length <= 31000000) {
            blocks.push({
              type: 'document',
              source: { type: 'base64', media_type: 'application/pdf', data: att.base64Data },
            });
          } else if (att.extractedText) {
            blocks.push({
              type: 'text',
              text: `[Attached file: ${att.fileName}]\n${att.extractedText}`,
            });
          } else if (Array.isArray(att.pageImagesBase64) && att.pageImagesBase64.length > 0) {
            blocks.push({ type: 'text', text: `[Attached PDF pages for ${att.fileName}]` });
            for (const pageB64 of att.pageImagesBase64) {
              blocks.push({
                type: 'image',
                source: { type: 'base64', media_type: 'image/jpeg', data: pageB64 },
              });
            }
          }
        }
        if (m.content) {
          blocks.push({ type: 'text', text: m.content });
        }
        return { role: m.role, content: blocks };
      });

    const body = {
      model: modelId,
      max_tokens: thinkMode ? 12000 : 8192,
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

  const openAiMessages = fittedMessages.map((m) => {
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
      } else {
        if (att.extractedText) {
          parts.push({
            type: 'text',
            text: `[Attached file: ${att.fileName}]\n${att.extractedText}`,
          });
        }
        if (Array.isArray(att.pageImagesBase64) && att.pageImagesBase64.length > 0) {
          if (!att.extractedText) {
            parts.push({ type: 'text', text: `[Attached PDF pages for ${att.fileName}]` });
          }
          for (const pageB64 of att.pageImagesBase64) {
            parts.push({
              type: 'image_url',
              image_url: { url: `data:image/jpeg;base64,${pageB64}` },
            });
          }
        }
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
  if (thinkMode && (modelId.startsWith('o1') || modelId.startsWith('o3') || modelId.startsWith('o4') || modelId.includes('gpt-5') || modelId.includes('gpt5') || modelId.includes('gpt-6') || modelId.includes('gpt6'))) {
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
