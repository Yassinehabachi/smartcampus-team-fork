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

async function post(path: string, body: unknown): Promise<string> {
  let res: Response;
  try {
    res = await fetch(path, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }
  const text = await res.text();
  if (!res.ok) throw new ApiError(res.status, text || `Erreur ${res.status}`);
  return text;
}

export async function login(email: string, password: string): Promise<LoginResponse> {
  return JSON.parse(await post("/api/auth/login", { email, password }));
}

export async function register(email: string, password: string): Promise<void> {
  await post("/api/auth/register", { email, password });
}

export async function listRooms(token: string): Promise<Room[]> {
  let response: Response;
  try {
    response = await fetch("/api/rooms", {
      headers: { Authorization: `Bearer ${token}` },
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Réessayez dans un instant.");
  }

  const text = await response.text();
  if (!response.ok) {
    throw new ApiError(response.status, text || `Erreur ${response.status}`);
  }

  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new ApiError(response.status, "Réponse invalide du serveur.");
  }
  if (!Array.isArray(data) || !data.every(isRoom)) {
    throw new ApiError(response.status, "Réponse invalide du serveur.");
  }
  return data;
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
