export class ApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export interface LoginResponse {
  token: string;
  tokenType: string;
}

export interface Room {
  id: number;
  name: string;
  capacity: number;
  equipment: string[];
}

export interface Reservation {
  id: number;
  roomId: number;
  roomName: string;
  roomCapacity?: number;
  date: string;
  timeSlot: string;
}

async function request(path: string, init?: RequestInit): Promise<string> {
  let response: Response;
  try {
    response = await fetch(path, init);
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  const text = await response.text();
  if (!response.ok) {
    throw new ApiError(response.status, text || `Erreur ${response.status}`);
  }
  return text;
}

async function getJsonArray<T>(
  path: string,
  token: string,
  guard: (value: unknown) => value is T,
): Promise<T[]> {
  const text = await request(path, {
    headers: { Authorization: `Bearer ${token}` },
  });
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new ApiError(200, "Réponse invalide du serveur.");
  }
  if (!Array.isArray(data) || !data.every(guard)) {
    throw new ApiError(200, "Réponse invalide du serveur.");
  }
  return data;
}

export async function login(email: string, password: string): Promise<LoginResponse> {
  return JSON.parse(await request("/api/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  }));
}

export async function register(email: string, password: string): Promise<void> {
  await request("/api/auth/register", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
}

export async function listRooms(token: string): Promise<Room[]> {
  return getJsonArray("/api/rooms", token, isRoom);
}

export async function listMyReservations(token: string): Promise<Reservation[]> {
  return getJsonArray("/api/reservations", token, isReservation);
}

export async function cancelReservation(token: string, id: number): Promise<void> {
  await request(`/api/reservations/${id}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${token}` },
  });
}

function isRoom(value: unknown): value is Room {
  if (typeof value !== "object" || value === null) return false;
  const room = value as Record<string, unknown>;
  return typeof room.id === "number"
    && typeof room.name === "string"
    && typeof room.capacity === "number"
    && Array.isArray(room.equipment)
    && room.equipment.every((item) => typeof item === "string");
}

function isReservation(value: unknown): value is Reservation {
  if (typeof value !== "object" || value === null) return false;
  const r = value as Record<string, unknown>;
  return typeof r.id === "number"
    && typeof r.roomId === "number"
    && typeof r.roomName === "string"
    && (r.roomCapacity === undefined || typeof r.roomCapacity === "number")
    && typeof r.date === "string"
    && typeof r.timeSlot === "string";
}
