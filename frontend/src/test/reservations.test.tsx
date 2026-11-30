import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { AuthProvider } from "../auth/AuthContext";
import {
  cancelReservation,
  listMyReservations,
  type Reservation,
} from "../api/client";

vi.mock("../api/client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../api/client")>();
  return { ...actual, listMyReservations: vi.fn(), cancelReservation: vi.fn() };
});

const reservations: Reservation[] = [
  { id: 1, roomId: 1, roomName: "Amphi A", roomCapacity: 150, date: "2026-12-01", timeSlot: "08:30-10:30" },
  { id: 2, roomId: 2, roomName: "Salle Informatique B1", roomCapacity: 30, date: "2026-12-02", timeSlot: "14:00-16:00" },
];

function jwt(exp: number, sub: string) {
  const encode = (value: object) => btoa(JSON.stringify(value)).replace(/=/g, "");
  return `${encode({ alg: "HS256" })}.${encode({ sub, exp })}.sig`;
}

function mount(path = "/reservations") {
  sessionStorage.setItem(
    "smartcampus.token",
    jwt(Math.floor(Date.now() / 1000) + 3600, "etudiant@smartcampus.ma"),
  );
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider><App /></AuthProvider>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  sessionStorage.clear();
  vi.mocked(listMyReservations).mockResolvedValue(reservations);
  vi.mocked(cancelReservation).mockResolvedValue(undefined);
});

describe("consultation des réservations (US-4)", () => {
  it("affiche les réservations et leurs détails pour l'utilisateur connecté", async () => {
    mount();

    expect(await screen.findByRole("heading", { name: "Amphi A" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Salle Informatique B1" })).toBeInTheDocument();
    expect(screen.getByText("08:30-10:30")).toBeInTheDocument();
    expect(screen.getByText("150 places")).toBeInTheDocument();
    expect(screen.getByText(/1 décembre 2026/i)).toBeInTheDocument();
    expect(listMyReservations).toHaveBeenCalledWith(expect.any(String));
  });

  it("affiche un message quand aucune réservation n'existe", async () => {
    vi.mocked(listMyReservations).mockResolvedValue([]);
    mount();

    expect(await screen.findByText("Aucune réservation")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Consulter les salles" })).toHaveAttribute("href", "/salles");
  });

  it("affiche une erreur si le chargement échoue", async () => {
    vi.mocked(listMyReservations).mockRejectedValue(new Error("réseau"));
    mount();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Impossible de charger vos réservations.",
    );
  });
});

describe("annulation d'une réservation avec confirmation (US-4)", () => {
  it("demande une confirmation avant d'annuler", async () => {
    const user = userEvent.setup();
    mount();

    await screen.findByRole("heading", { name: "Amphi A" });
    const card = screen.getAllByRole("article")[0];

    await user.click(within(card).getByRole("button", { name: "Annuler la réservation" }));

    expect(within(card).getByRole("alertdialog")).toBeInTheDocument();
    expect(within(card).getByRole("button", { name: /confirmer/i })).toBeInTheDocument();
    expect(within(card).getByRole("button", { name: "Retour" })).toBeInTheDocument();
  });

  it("retire la carte après confirmation de l'annulation", async () => {
    const user = userEvent.setup();
    mount();

    await screen.findByRole("heading", { name: "Amphi A" });
    const card = screen.getAllByRole("article")[0];

    await user.click(within(card).getByRole("button", { name: "Annuler la réservation" }));
    await user.click(within(card).getByRole("button", { name: /confirmer/i }));

    expect(cancelReservation).toHaveBeenCalledWith(expect.any(String), 1);
    expect(screen.queryByRole("heading", { name: "Amphi A" })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Salle Informatique B1" })).toBeInTheDocument();
  });

  it("annule la confirmation en cliquant sur Retour", async () => {
    const user = userEvent.setup();
    mount();

    await screen.findByRole("heading", { name: "Amphi A" });
    const card = screen.getAllByRole("article")[0];

    await user.click(within(card).getByRole("button", { name: "Annuler la réservation" }));
    await user.click(within(card).getByRole("button", { name: "Retour" }));

    expect(cancelReservation).not.toHaveBeenCalled();
    expect(within(card).getByRole("button", { name: "Annuler la réservation" })).toBeInTheDocument();
  });

  it("affiche une erreur si l'annulation échoue", async () => {
    const { ApiError } = await import("../api/client");
    vi.mocked(cancelReservation).mockRejectedValue(new ApiError(500, "Erreur serveur."));
    const user = userEvent.setup();
    mount();

    await screen.findByRole("heading", { name: "Amphi A" });
    const card = screen.getAllByRole("article")[0];

    await user.click(within(card).getByRole("button", { name: "Annuler la réservation" }));
    await user.click(within(card).getByRole("button", { name: /confirmer/i }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Erreur serveur.");
    expect(screen.getByRole("heading", { name: "Amphi A" })).toBeInTheDocument();
  });
});
