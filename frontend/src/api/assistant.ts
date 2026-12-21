import { ApiError } from "./client";

export interface ToolTrace {
  tool: string;
  label: string;
}

export interface ChatAnswer {
  reply: string;
  tools: ToolTrace[];
  model: string;
  latencyMs: number;
}

export interface ChatTurn {
  role: "user" | "assistant";
  content: string;
}

export interface AssistantStatus {
  configured: boolean;
  model: string;
  provider: string;
}

async function readErrorMessage(response: Response): Promise<string> {
  const text = await response.text();
  try {
    const parsed = JSON.parse(text) as { message?: unknown };
    if (typeof parsed.message === "string" && parsed.message.trim() !== "") {
      return parsed.message;
    }
  } catch {
    // Réponse non JSON : on garde le texte brut.
  }
  return text || `Erreur ${response.status}`;
}

export async function assistantStatus(token: string): Promise<AssistantStatus> {
  let response: Response;
  try {
    response = await fetch("/api/assistant/status", {
      headers: { Authorization: `Bearer ${token}` },
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response));
  }
  const data = (await response.json()) as Partial<AssistantStatus>;
  return {
    configured: data.configured === true,
    model: typeof data.model === "string" ? data.model : "",
    provider: typeof data.provider === "string" ? data.provider : "",
  };
}

export async function askAssistant(
  token: string,
  message: string,
  history: ChatTurn[],
): Promise<ChatAnswer> {
  let response: Response;
  try {
    response = await fetch("/api/assistant/chat", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({ message, history }),
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response));
  }
  const data = (await response.json()) as Partial<ChatAnswer>;
  if (typeof data.reply !== "string") {
    throw new ApiError(response.status, "Réponse invalide de l'assistant.");
  }
  return {
    reply: data.reply,
    tools: Array.isArray(data.tools) ? data.tools : [],
    model: typeof data.model === "string" ? data.model : "",
    latencyMs: typeof data.latencyMs === "number" ? data.latencyMs : 0,
  };
}
