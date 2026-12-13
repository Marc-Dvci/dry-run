// One question to a chat model behind an OpenAI-compatible API, with others to turn to when it cannot answer.

/** Alibaba Cloud Model Studio, international. */
export const MODEL_STUDIO = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions";

/**
 * Asks each model in turn until one answers, for at most `patience` milliseconds in all. A model whose quota is spent,
 * or which is down, is passed over.
 * Resolves to `{ model, text }`, or null when none answered.
 */
export async function ask({ models, key, url = MODEL_STUDIO, fetcher = fetch, timeout = 6_000, patience = 20_000 }, instructions, question) {
  const until = Date.now() + patience;
  for (const model of models) {
    const left = until - Date.now();
    if (left <= 0) break;
    try {
      const response = await fetcher(url, {
        method: "POST",
        headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
        signal: AbortSignal.timeout(Math.min(timeout, left)),
        body: JSON.stringify({
          model,
          messages: [
            { role: "system", content: instructions },
            { role: "user", content: question },
          ],
          temperature: 0.2,
          max_tokens: 400,
          response_format: { type: "json_object" },
          enable_thinking: false,
        }),
      });
      if (!response.ok) continue;
      const text = (await response.json()).choices?.[0]?.message?.content;
      if (typeof text === "string" && text.trim()) return { model, text };
    } catch {
      // Timed out or unreachable: the next one may answer.
    }
  }
  return null;
}
