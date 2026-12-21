import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { AuthProvider } from "../auth/AuthContext";
import { ApiError } from "../api/client";
import { askAssistant, assistantStatus } from "../api/assistant";

vi.mock("../api/assistant", () => ({
  askAssistant: vi.fn(),
  assistantStatus: vi.fn(),
}));

function jwt(exp: number, sub: string) {
  const encode = (value: object) => btoa(JSON.stringify(value)).replace(/=/g, "");
  return `${encode({ alg: "HS256" })}.${encode({ sub, exp })}.sig`;
}

function mount() {
  sessionStorage.setItem(
    "smartcampus.token",
    jwt(Math.floor(Date.now() / 1000) + 3600, "etudiant@smartcampus.ma"),
  );
  return render(
    <MemoryRouter initialEntries={["/assistant"]}>
      <AuthProvider><App /></AuthProvider>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  sessionStorage.clear();
  vi.mocked(assistantStatus).mockResolvedValue({
    configured: true,
    model: "openai/gpt-oss-120b",
    provider: "Groq (modele open source)",
  });
  vi.mocked(askAssistant).mockResolvedValue({
    reply: "La salle B1 est libre demain a 10:00.",
    tools: [{ tool: "check_availability", label: "Disponibilites verifiees" }],
    model: "openai/gpt-oss-120b",
    latencyMs: 850,
  });
});

afterEach(() => {
  vi.clearAllMocks();
});

describe("assistant conversationnel", () => {
  it("affiche le modele et les suggestions de depart", async () => {
    mount();
    expect(await screen.findByText("openai/gpt-oss-120b")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Quelles salles sont libres demain/i })).toBeInTheDocument();
  });

  it("envoie une suggestion et affiche la reponse avec les outils consultes", async () => {
    mount();
    const suggestion = await screen.findByRole("button", {
      name: /Quelle salle pour 30 personnes avec un projecteur/i,
    });
    await userEvent.click(suggestion);

    expect(askAssistant).toHaveBeenCalledWith(
      expect.any(String),
      "Quelle salle pour 30 personnes avec un projecteur ?",
      [],
    );
    expect(await screen.findByText(/La salle B1 est libre demain a 10:00/i)).toBeInTheDocument();
    expect(screen.getByText("Disponibilites verifiees")).toBeInTheDocument();
  });

  it("envoie la question saisie avec l'historique", async () => {
    mount();
    const input = await screen.findByLabelText("Votre question");
    await userEvent.type(input, "Et vendredi a 14h ?");
    await userEvent.click(screen.getByRole("button", { name: "Envoyer" }));

    expect(await screen.findByText(/La salle B1 est libre/i)).toBeInTheDocument();
    expect(askAssistant).toHaveBeenLastCalledWith(
      expect.any(String),
      "Et vendredi a 14h ?",
      [],
    );
  });

  it("affiche l'erreur du serveur quand le LLM est indisponible", async () => {
    vi.mocked(askAssistant).mockRejectedValue(new ApiError(503, "Le service LLM est injoignable pour le moment."));
    mount();
    const input = await screen.findByLabelText("Votre question");
    await userEvent.type(input, "Bonjour");
    await userEvent.click(screen.getByRole("button", { name: "Envoyer" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(/LLM est injoignable/i);
  });

  it("previent quand aucune cle API n'est configuree", async () => {
    vi.mocked(assistantStatus).mockResolvedValue({ configured: false, model: "", provider: "" });
    mount();
    expect(await screen.findByRole("alert")).toHaveTextContent(/ASSISTANT_LLM_API_KEY/);
  });
});
