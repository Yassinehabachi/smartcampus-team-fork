import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { ApiError } from "../api/client";
import {
  askAssistant,
  assistantStatus,
  confirmAssistantAction,
  discardAssistantAction,
  type AssistantStatus,
  type ChatTurn,
  type PendingAction,
  type ToolTrace,
} from "../api/assistant";
import { useAuth } from "../auth/AuthContext";
import { AppShell } from "../components/AppShell";
import { MessageText } from "../components/MessageText";

interface Message {
  id: number;
  role: "user" | "assistant";
  content: string;
  tools?: ToolTrace[];
  model?: string;
  latencyMs?: number;
  /** Proposition préparée par l'assistant, en attente de confirmation. */
  action?: PendingAction | null;
  actionBusy?: boolean;
  actionError?: string | null;
  actionDone?: string | null;
}

const SUGGESTIONS = [
  "Quelles salles sont libres demain à 10h ?",
  "Quelle salle pour 30 personnes avec un projecteur ?",
  "Quelles sont mes réservations ?",
  "Réserve-moi une salle demain de 10h à 12h",
];

export function AssistantPage() {
  const { token } = useAuth();
  const [messages, setMessages] = useState<Message[]>([]);
  const [input, setInput] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<AssistantStatus | null>(null);
  const nextId = useRef(1);
  const logRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!token) return;
    let active = true;
    assistantStatus(token)
      .then((result) => { if (active) setStatus(result); })
      .catch(() => { if (active) setStatus(null); });
    return () => { active = false; };
  }, [token]);

  useEffect(() => {
    const log = logRef.current;
    if (log) log.scrollTop = log.scrollHeight;
  }, [messages, pending]);

  async function send(question: string) {
    const text = question.trim();
    if (text === "" || pending || !token) return;

    const history: ChatTurn[] = messages
      .slice(-8)
      .map((message) => ({ role: message.role, content: message.content }));

    setMessages((current) => [
      ...current,
      { id: nextId.current++, role: "user", content: text },
    ]);
    setInput("");
    setError(null);
    setPending(true);

    try {
      const answer = await askAssistant(token, text, history);
      setMessages((current) => [
        ...current,
        {
          id: nextId.current++,
          role: "assistant",
          content: answer.reply,
          tools: answer.tools,
          model: answer.model,
          latencyMs: answer.latencyMs,
          action: answer.action,
          actionError: null,
          actionDone: null,
        },
      ]);
    } catch (cause) {
      setError(cause instanceof ApiError
        ? cause.message
        : "L'assistant n'a pas répondu. Réessayez dans un instant.");
    } finally {
      setPending(false);
    }
  }

  function patchMessage(id: number, patch: Partial<Message>) {
    setMessages((current) => current.map((message) => (
      message.id === id ? { ...message, ...patch } : message
    )));
  }

  async function confirmAction(message: Message) {
    if (!token || !message.action || message.actionBusy) return;
    patchMessage(message.id, { actionBusy: true, actionError: null });
    try {
      const result = await confirmAssistantAction(token, message.action.id);
      patchMessage(message.id, {
        actionBusy: false,
        action: null,
        actionDone: result.message,
      });
    } catch (cause) {
      patchMessage(message.id, {
        actionBusy: false,
        actionError: cause instanceof ApiError
          ? cause.message
          : "L'action n'a pas pu être confirmée. Réessayez.",
      });
    }
  }

  async function cancelAction(message: Message) {
    if (!token || !message.action || message.actionBusy) return;
    const action = message.action;
    patchMessage(message.id, { actionBusy: true, actionError: null });
    try {
      await discardAssistantAction(token, action.id);
      patchMessage(message.id, { actionBusy: false, action: null, actionDone: "Proposition annulée." });
    } catch (cause) {
      patchMessage(message.id, {
        actionBusy: false,
        actionError: cause instanceof ApiError
          ? cause.message
          : "Impossible d'abandonner la proposition. Réessayez.",
      });
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void send(input);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      void send(input);
    }
  }

  const notConfigured = status !== null && !status.configured;

  return (
    <AppShell>
      <main className="content">
        <h1>Assistant SmartCampus</h1>
        <p className="muted">
          Posez une question en langage naturel : l'assistant consulte les salles, les équipements et les
          réservations réelles de l'application, et peut préparer une réservation à confirmer.
        </p>

        {notConfigured && (
          <p className="alert err" role="alert">
            Assistant non configuré : définissez la variable <code>ASSISTANT_LLM_API_KEY</code> (clé Groq
            gratuite) puis redémarrez le serveur.
          </p>
        )}

        <section className="chat" aria-label="Conversation avec l'assistant">
          <div className="chat-head">
            <div>
              <h2>Conversation</h2>
              {status?.configured && (
                <p className="chat-model">
                  Modèle <strong>{status.model}</strong> · {status.provider} · open source
                </p>
              )}
            </div>
            {messages.length > 0 && (
              <button
                type="button"
                className="btn ghost"
                onClick={() => { setMessages([]); setError(null); }}
                disabled={pending}
              >
                Effacer
              </button>
            )}
          </div>

          <div className="chat-log" role="log" aria-live="polite" ref={logRef}>
            {messages.length === 0 && !pending && (
              <div className="chat-empty">
                <p>Commencez par une question, par exemple :</p>
                <ul>
                  {SUGGESTIONS.map((suggestion) => (
                    <li key={suggestion}>
                      <button type="button" className="chat-suggestion" onClick={() => void send(suggestion)}>
                        {suggestion}
                      </button>
                    </li>
                  ))}
                </ul>
              </div>
            )}

            {messages.map((message) => (
              <article key={message.id} className={`msg ${message.role}`}>
                <span className="msg-role">{message.role === "user" ? "Vous" : "Assistant"}</span>
                <MessageText content={message.content} />
                {message.tools && message.tools.length > 0 && (
                  <ul className="msg-tools" aria-label="Données consultées">
                    {message.tools.map((tool, index) => (
                      <li key={`${tool.tool}-${index}`}>{tool.label}</li>
                    ))}
                  </ul>
                )}
                {message.action && (
                  <div className="action-card" role="group" aria-label="Proposition à confirmer">
                    <p className="action-title">À confirmer</p>
                    <p className="action-summary">{message.action.summary}</p>
                    <p className="action-hint">
                      Rien n'est enregistré avant votre confirmation. Cette proposition expire au bout
                      de 10 minutes.
                    </p>
                    <div className="confirm">
                      <button
                        type="button"
                        className="btn primary action-confirm"
                        onClick={() => void confirmAction(message)}
                        disabled={message.actionBusy}
                      >
                        {message.actionBusy ? "Confirmation…" : "Confirmer"}
                      </button>
                      <button
                        type="button"
                        className="btn ghost"
                        onClick={() => void cancelAction(message)}
                        disabled={message.actionBusy}
                      >
                        Annuler
                      </button>
                    </div>
                    {message.actionError && (
                      <p className="alert err" role="alert">{message.actionError}</p>
                    )}
                  </div>
                )}

                {message.actionDone && (
                  <p className="action-done" role="status">{message.actionDone}</p>
                )}

                {message.role === "assistant" && message.latencyMs ? (
                  <span className="msg-meta">
                    {message.model} · {(message.latencyMs / 1000).toFixed(1)} s
                  </span>
                ) : null}
              </article>
            ))}

            {pending && (
              <article className="msg assistant pending">
                <span className="msg-role">Assistant</span>
                <p className="msg-text">Recherche dans les salles et les réservations…</p>
              </article>
            )}

            {error && <p className="alert err" role="alert">{error}</p>}
          </div>

          <form className="chat-form" onSubmit={handleSubmit}>
            <label className="sr-only" htmlFor="assistant-input">Votre question</label>
            <textarea
              id="assistant-input"
              rows={2}
              value={input}
              placeholder="Ex. : quelles salles sont libres vendredi à 14h ?"
              onChange={(event) => setInput(event.target.value)}
              onKeyDown={handleKeyDown}
              disabled={pending}
            />
            <button className="btn primary chat-send" type="submit" disabled={pending || input.trim() === ""}>
              {pending ? "…" : "Envoyer"}
            </button>
          </form>
          <p className="chat-note">
            L'assistant peut préparer une réservation ou une annulation, mais rien n'est enregistré
            avant votre confirmation.
          </p>
        </section>
      </main>
    </AppShell>
  );
}
