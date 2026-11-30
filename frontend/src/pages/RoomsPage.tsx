import { useEffect, useMemo, useState } from "react";
import { ApiError, listRooms, type Room } from "../api/client";
import { useAuth } from "../auth/AuthContext";
import { AppShell } from "../components/AppShell";

export function RoomsPage() {
  const { token } = useAuth();
  const [rooms, setRooms] = useState<Room[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState("");
  const [minimumCapacity, setMinimumCapacity] = useState("");
  const [selectedEquipment, setSelectedEquipment] = useState<string[]>([]);

  useEffect(() => {
    if (!token) return;

    let active = true;
    setLoading(true);
    setError(null);
    listRooms(token)
      .then((result) => {
        if (active) setRooms(result);
      })
      .catch((cause: unknown) => {
        if (!active) return;
        setError(cause instanceof ApiError
          ? cause.message
          : "Impossible de charger les salles. Réessayez.");
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [token]);

  const equipmentOptions = useMemo(
    () => [...new Set(rooms.flatMap((room) => room.equipment))].sort((a, b) => a.localeCompare(b)),
    [rooms],
  );
  const filteredRooms = useMemo(() => {
    const query = search.trim().toLocaleLowerCase();
    const capacity = minimumCapacity === "" ? 0 : Number(minimumCapacity);

    return rooms.filter((room) => {
      const matchesSearch = !query
        || room.name.toLocaleLowerCase().includes(query)
        || room.equipment.some((item) => item.toLocaleLowerCase().includes(query));
      const matchesCapacity = room.capacity >= capacity;
      const matchesEquipment = selectedEquipment.every((item) => room.equipment.includes(item));
      return matchesSearch && matchesCapacity && matchesEquipment;
    });
  }, [rooms, search, minimumCapacity, selectedEquipment]);

  function toggleEquipment(equipment: string) {
    setSelectedEquipment((current) => current.includes(equipment)
      ? current.filter((item) => item !== equipment)
      : [...current, equipment]);
  }

  function clearFilters() {
    setSearch("");
    setMinimumCapacity("");
    setSelectedEquipment([]);
  }

  const hasFilters = search !== "" || minimumCapacity !== "" || selectedEquipment.length > 0;

  return (
    <AppShell>
      <main className="content">
        <h1>Salles disponibles</h1>
        <p className="muted">Trouvez un espace adapté à votre activité.</p>

        <section className="room-filters" aria-label="Filtres des salles">
          <label className="room-search">
            Rechercher une salle
            <input
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Nom ou équipement"
            />
          </label>
          <label>
            Capacité minimale
            <input
              type="number"
              min="1"
              value={minimumCapacity}
              onChange={(event) => setMinimumCapacity(event.target.value)}
              placeholder="Nombre de personnes"
            />
          </label>
          {equipmentOptions.length > 0 && (
            <fieldset className="equipment-filter">
              <legend>Équipements</legend>
              <div className="equipment-options">
                {equipmentOptions.map((item) => (
                  <label key={item}>
                    <input
                      type="checkbox"
                      checked={selectedEquipment.includes(item)}
                      onChange={() => toggleEquipment(item)}
                    />
                    {item}
                  </label>
                ))}
              </div>
            </fieldset>
          )}
          {hasFilters && (
            <button className="btn ghost clear-filters" onClick={clearFilters}>
              Effacer les filtres
            </button>
          )}
        </section>

        {loading ? (
          <p role="status">Chargement des salles…</p>
        ) : error ? (
          <p className="alert err" role="alert">{error}</p>
        ) : filteredRooms.length === 0 ? (
          <section className="empty">
            <h2>{rooms.length === 0 ? "Aucune salle disponible" : "Aucun résultat"}</h2>
            <p className="muted">
              {rooms.length === 0
                ? "Les salles disponibles apparaîtront ici."
                : "Modifiez votre recherche ou vos filtres."}
            </p>
          </section>
        ) : (
          <section className="room-list" aria-label="Liste des salles">
            {filteredRooms.map((room) => (
              <article className="room-card" key={room.id}>
                <div className="room-card-heading">
                  <h2>{room.name}</h2>
                  <span className="room-capacity">{room.capacity} places</span>
                </div>
                <h3>Équipements</h3>
                {room.equipment.length > 0 ? (
                  <ul className="equipment-list">
                    {room.equipment.map((item) => <li key={item}>{item}</li>)}
                  </ul>
                ) : (
                  <p className="muted room-no-equipment">Aucun équipement renseigné.</p>
                )}
              </article>
            ))}
          </section>
        )}
      </main>
    </AppShell>
  );
}
