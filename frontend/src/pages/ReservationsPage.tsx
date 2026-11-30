import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { ApiError, cancelReservation, listMyReservations, type Reservation } from "../api/client";
import { useAuth } from "../auth/AuthContext";
import { AppShell } from "../components/AppShell";

function formatDate(iso: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso);
  const date = match
    ? new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]))
    : new Date(iso);
  return Number.isNaN(date.getTime())
    ? iso
    : date.toLocaleDateString("fr-FR", {
        weekday: "long", year: "numeric", month: "long", day: "numeric",
      });
}

export function ReservationsPage() {
  const { token } = useAuth();
  const [reservations, setReservations] = useState<Reservation[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [confirmId, setConfirmId] = useState<number | null>(null);
  const [cancelError, setCancelError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    let active = true;
    setLoading(true);
    setError(null);

    listMyReservations(token)
      .then((data) => { if (active) setReservations(data); })
      .catch((cause: unknown) => {
        if (!active) return;
        setError(cause instanceof ApiError
          ? cause.message
          : "Impossible de charger vos réservations. Réessayez.");
      })
      .finally(() => { if (active) setLoading(false); });

    return () => { active = false; };
  }, [token]);

  async function handleCancel(id: number) {
    if (!token) return;
    setCancellingId(id);
    setCancelError(null);
    try {
      await cancelReservation(token, id);
      setReservations((prev) => prev.filter((r) => r.id !== id));
      setConfirmId(null);
    } catch (cause: unknown) {
      setCancelError(cause instanceof ApiError
        ? cause.message
        : "Impossible d'annuler la réservation. Réessayez.");
    } finally {
      setCancellingId(null);
    }
  }

  return (
    <AppShell>
      <main className="content">
        <h1>Mes réservations</h1>
        <p className="muted">Consultez et gérez vos réservations de salles.</p>

        {cancelError && (
          <p className="alert err" role="alert">{cancelError}</p>
        )}

        {loading ? (
          <p role="status">Chargement de vos réservations…</p>
        ) : error ? (
          <p className="alert err" role="alert">{error}</p>
        ) : reservations.length === 0 ? (
          <section className="empty">
            <h2>Aucune réservation</h2>
            <p className="muted">Vous n'avez pas encore effectué de réservation.</p>
            <Link className="btn primary room-link" to="/salles">Consulter les salles</Link>
          </section>
        ) : (
          <section className="reservation-list" aria-label="Liste de mes réservations">
            {reservations.map((res) => (
              <article className="reservation-card" key={res.id}>
                <div className="reservation-card-heading">
                  <h2>{res.roomName}</h2>
                  <span className="reservation-slot">{res.timeSlot}</span>
                </div>
                <dl className="reservation-details">
                  <div>
                    <dt>Date</dt>
                    <dd className="reservation-date">{formatDate(res.date)}</dd>
                  </div>
                  {res.roomCapacity !== undefined && (
                    <div>
                      <dt>Capacité</dt>
                      <dd>{res.roomCapacity} places</dd>
                    </div>
                  )}
                </dl>

                {confirmId === res.id ? (
                  <span
                    className="confirm"
                    role="alertdialog"
                    aria-label={`Confirmer l'annulation de la réservation pour ${res.roomName}`}
                  >
                    <button
                      className="btn danger"
                      onClick={() => handleCancel(res.id)}
                      disabled={cancellingId === res.id}
                    >
                      {cancellingId === res.id ? "Annulation…" : "Confirmer l'annulation"}
                    </button>
                    <button
                      className="btn ghost"
                      onClick={() => setConfirmId(null)}
                      disabled={cancellingId === res.id}
                    >
                      Retour
                    </button>
                  </span>
                ) : (
                  <button
                    className="btn ghost"
                    onClick={() => setConfirmId(res.id)}
                  >
                    Annuler la réservation
                  </button>
                )}
              </article>
            ))}
          </section>
        )}
      </main>
    </AppShell>
  );
}
