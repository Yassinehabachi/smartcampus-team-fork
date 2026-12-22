import { ApiError } from "./client";

export interface ToolTrace {
  tool: string;
  label: string;
}

export interface PendingAction {
  id: string;
  type: "reservation_create" | "reservation_cancel";
  roomId: number;
  roomName: string;
  date: string;
  timeSlot: string;
  summary: string;
  expiresAt: string;
}

export interface ActionResult {
  type: string;
  status: string;
  roomId: number;
  roomName: string;
  date: string;
  timeSlot: string;
  message: string;
}

export interface ChatAnswer {
  reply: string;
  tools: ToolTrace[];
  model: string;
  latencyMs: number;
  action: PendingAction | null;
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
    action: isPendingAction(data.action) ? data.action : null,
  };
}

/**
 * Confirme une proposition préparée par l'assistant. C'est le seul chemin d'écriture :
 * la réservation (ou l'annulation) n'est enregistrée qu'ici, après le clic de l'utilisateur.
 */
export async function confirmAssistantAction(token: string, actionId: string): Promise<ActionResult> {
  let response: Response;
  try {
    response = await fetch(`/api/assistant/actions/${encodeURIComponent(actionId)}/confirm`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response));
  }
  const data = (await response.json()) as Partial<ActionResult>;
  if (typeof data.message !== "string") {
    throw new ApiError(response.status, "Réponse invalide du serveur.");
  }
  return {
    type: typeof data.type === "string" ? data.type : "",
    status: typeof data.status === "string" ? data.status : "",
    roomId: typeof data.roomId === "number" ? data.roomId : 0,
    roomName: typeof data.roomName === "string" ? data.roomName : "",
    date: typeof data.date === "string" ? data.date : "",
    timeSlot: typeof data.timeSlot === "string" ? data.timeSlot : "",
    message: data.message,
  };
}

/** Abandonne une proposition (l'utilisateur ne veut plus réserver ou annuler). */
export async function discardAssistantAction(token: string, actionId: string): Promise<void> {
  let response: Response;
  try {
    response = await fetch(`/api/assistant/actions/${encodeURIComponent(actionId)}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${token}` },
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response));
  }
}

function isPendingAction(value: unknown): value is PendingAction {
  if (typeof value !== "object" || value === null) return false;
  const action = value as Record<string, unknown>;
  return typeof action.id === "string"
    && typeof action.type === "string"
    && typeof action.roomName === "string"
    && typeof action.date === "string"
    && typeof action.timeSlot === "string"
    && typeof action.summary === "string";
}
