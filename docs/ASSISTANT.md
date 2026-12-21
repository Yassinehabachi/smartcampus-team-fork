# Assistant conversationnel SmartCampus

Assistant en langage naturel intégré à l'application : il répond sur les salles, les équipements,
les disponibilités et les réservations en lisant les **données réelles** de la base.

Ce n'est pas un chatbot à mots-clés : les réponses viennent d'un **LLM open source**
(`openai/gpt-oss-120b`, poids ouverts, licence Apache 2.0) hébergé sur le palier gratuit de Groq,
piloté par **function calling** sur les données de SmartCampus.

## Fonctionnement

```
Navigateur (page Assistant)
   │  POST /api/assistant/chat  (JWT)
   ▼
AssistantController ──► AssistantService ──► GroqLlmClient ──► API Groq (chat/completions)
                              │                                     │
                              │  ◄── demande d'outil (tool_calls) ◄──┘
                              ▼
                        AssistantTools ──► RoomRepository / ReservationRepository (PostgreSQL)
```

1. Le service envoie au modèle un prompt système (rôle, date du jour, utilisateur connecté, règles)
   et l'historique récent de la conversation.
2. Le modèle choisit un ou plusieurs outils : `list_rooms`, `room_details`, `check_availability`,
   `day_reservations`, `my_reservations`.
3. Les outils lisent la base et renvoient du JSON ; le modèle rédige la réponse finale à partir de
   ces données (boucle limitée à 4 tours).
4. La réponse revient avec la trace des outils consultés, affichée sous forme de puces dans l'interface.

Aucun outil n'écrit en base : l'assistant conseille, la réservation se fait dans l'application.

## Garde-fous

- Authentification JWT obligatoire (`/api/assistant/**`).
- Limite de débit : 30 questions / 10 minutes par utilisateur (HTTP 429).
- Question vide ou > 2000 caractères refusée (HTTP 400).
- Panne du fournisseur LLM : HTTP 503 avec message clair, l'interface affiche l'erreur.
- Clé API uniquement côté serveur, jamais dans le front ni dans le dépôt.

## Configuration

| Variable | Défaut | Rôle |
|---|---|---|
| `ASSISTANT_LLM_API_KEY` | *(vide)* | Clé du fournisseur. Sans clé, l'interface affiche « Assistant non configuré ». |
| `ASSISTANT_LLM_MODEL` | `openai/gpt-oss-120b` | Modèle open source. |
| `ASSISTANT_LLM_BASE_URL` | `https://api.groq.com/openai/v1` | Tout fournisseur compatible OpenAI (Ollama, vLLM, OpenRouter…). |
| `ASSISTANT_LLM_TIMEOUT_SECONDS` | `30` | Délai maximal d'un appel. |
| `ASSISTANT_LLM_MAX_TOKENS` | `900` | Longueur maximale d'une réponse. |
| `ASSISTANT_RATE_LIMIT_REQUESTS` | `30` | Questions par fenêtre et par utilisateur. |
| `ASSISTANT_RATE_LIMIT_WINDOW_MINUTES` | `10` | Taille de la fenêtre. |

### Obtenir une clé gratuite (2 minutes)

1. https://console.groq.com → connexion avec l'adresse e-mail, puis clic sur le lien reçu.
2. Menu **API Keys** → **Create API Key** → copier la clé (`gsk_...`).
3. La déclarer comme variable d'environnement, jamais dans le code :

```bash
# exécution locale (mvn / IDE)
export ASSISTANT_LLM_API_KEY=gsk_...
# docker compose : dans le fichier .env à la racine (ignoré par git)
ASSISTANT_LLM_API_KEY=gsk_...
```

## Lancer la démonstration sans PostgreSQL

```bash
mvn -Pdemo spring-boot:run -Dspring-boot.run.profiles=demo   # base H2 en mémoire + données fictives
cd frontend && npm install && npm run dev                    # http://localhost:5173
```

Créer un compte via l'écran d'inscription, puis ouvrir l'onglet **Assistant**.

## Tests

```bash
mvn test                  # 41 tests (dont 12 sur l'assistant)
cd frontend && npm test   # 33 tests (dont 5 sur la page Assistant)
```

Couvert : exécution des outils et ancrage sur les données réelles, transmission de l'historique,
refus des questions vides, absence de clé, limitation de débit, erreurs HTTP 401/503/429,
affichage de la réponse, des outils consultés et des erreurs dans l'interface.

## Exemples de questions

- « Quelles salles sont libres demain à 10h ? »
- « Quelle salle pour 30 personnes avec un projecteur ? »
- « Quelles sont mes réservations ? »
- « Combien de places dans l'Amphi A ? »
