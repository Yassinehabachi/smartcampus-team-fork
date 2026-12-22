import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { AuthProvider } from "../auth/AuthContext";
import { ApiError } from "../api/client";
import {
  askAssistant,
  assistantStatus,
  confirmAssistantAction,
  discardAssistantAction,
} from "../api/assistant";

vi.mock("../api/assistant", () => ({
  askAssistant: vi.fn(),
  assistantStatus: vi.fn(),
  confirmAssistantAction: vi.fn(),
  discardAssistantAction: vi.fn(),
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
    action: null,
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

  it("affiche une proposition de reservation et la confirme", async () => {
    vi.mocked(askAssistant).mockResolvedValue({
      reply: "La salle B1 est libre demain de 10:00 a 12:00 : confirmez la proposition pour l'enregistrer.",
      tools: [{ tool: "prepare_reservation", label: "Proposition de reservation preparee" }],
      model: "openai/gpt-oss-120b",
      latencyMs: 900,
      action: {
        id: "action-1",
        type: "reservation_create",
        roomId: 2,
        roomName: "Salle B1",
        date: "2030-03-12",
        timeSlot: "10:00-12:00",
        summary: "Reserver « Salle B1 » le mardi 12 mars 2030, de 10:00 a 12:00",
        expiresAt: "2030-01-01T00:00:00Z",
      },
    });
    vi.mocked(confirmAssistantAction).mockResolvedValue({
      type: "reservation_create",
      status: "confirmed",
      roomId: 2,
      roomName: "Salle B1",
      date: "2030-03-12",
      timeSlot: "10:00-12:00",
      message: "Reservation confirmee : « Salle B1 » le mardi 12 mars 2030, de 10:00 a 12:00.",
    });

    mount();
    const input = await screen.findByLabelText("Votre question");
    await userEvent.type(input, "Reserve la salle B1 demain de 10h a 12h");
    await userEvent.click(screen.getByRole("button", { name: "Envoyer" }));

    expect(await screen.findByText(/Reserver « Salle B1 »/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Confirmer" }));

    expect(confirmAssistantAction).toHaveBeenCalledWith(expect.any(String), "action-1");
    expect(await screen.findByRole("status")).toHaveTextContent(/Reservation confirmee/i);
    expect(screen.queryByRole("button", { name: "Confirmer" })).not.toBeInTheDocument();
  });

  it("abandonne une proposition sans rien enregistrer", async () => {
    vi.mocked(askAssistant).mockResolvedValue({
      reply: "Proposition prete.",
      tools: [{ tool: "prepare_reservation", label: "Proposition de reservation preparee" }],
      model: "openai/gpt-oss-120b",
      latencyMs: 700,
      action: {
        id: "action-2",
        type: "reservation_create",
        roomId: 2,
        roomName: "Salle B1",
        date: "2030-03-12",
        timeSlot: "10:00-12:00",
        summary: "Reserver « Salle B1 » le mardi 12 mars 2030, de 10:00 a 12:00",
        expiresAt: "2030-01-01T00:00:00Z",
      },
    });
    vi.mocked(discardAssistantAction).mockResolvedValue(undefined);

    mount();
    const input = await screen.findByLabelText("Votre question");
    await userEvent.type(input, "Reserve la salle B1");
    await userEvent.click(screen.getByRole("button", { name: "Envoyer" }));

    await screen.findByText(/Reserver « Salle B1 »/);
    await userEvent.click(screen.getByRole("button", { name: "Annuler" }));

    expect(discardAssistantAction).toHaveBeenCalledWith(expect.any(String), "action-2");
    expect(await screen.findByRole("status")).toHaveTextContent(/Proposition annulée/i);
    expect(confirmAssistantAction).not.toHaveBeenCalled();
  });

  it("affiche l'erreur quand la confirmation echoue (creneau pris entre-temps)", async () => {
    vi.mocked(askAssistant).mockResolvedValue({
      reply: "Proposition prete.",
      tools: [],
      model: "openai/gpt-oss-120b",
      latencyMs: 700,
      action: {
        id: "action-3",
        type: "reservation_create",
        roomId: 2,
        roomName: "Salle B1",
        date: "2030-03-12",
        timeSlot: "10:00-12:00",
        summary: "Reserver « Salle B1 » le mardi 12 mars 2030, de 10:00 a 12:00",
        expiresAt: "2030-01-01T00:00:00Z",
      },
    });
    vi.mocked(confirmAssistantAction).mockRejectedValue(
      new ApiError(409, "Ce creneau est deja reserve pour cette salle."),
    );

    mount();
    const input = await screen.findByLabelText("Votre question");
    await userEvent.type(input, "Reserve la salle B1");
    await userEvent.click(screen.getByRole("button", { name: "Envoyer" }));

    await screen.findByText(/Reserver « Salle B1 »/);
    await userEvent.click(screen.getByRole("button", { name: "Confirmer" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(/deja reserve/i);
  });
});
