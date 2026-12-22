# Assistant conversationnel SmartCampus

Assistant en langage naturel intégré à l'application : il répond sur les salles, les équipements,
les disponibilités et les réservations en lisant les **données réelles** de la base, et il peut
**préparer** une réservation ou une annulation que l'utilisateur confirme d'un clic.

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

1. Le service envoie au modèle un prompt système (rôle, date du jour, règles) et l'historique
   récent de la conversation.
2. Le modèle choisit un ou plusieurs outils, en lecture : `list_rooms`, `room_details`,
   `check_availability`, `day_reservations`, `my_reservations` ; ou en préparation d'action :
   `prepare_reservation`, `prepare_cancellation`.
3. Les outils lisent la base et renvoient du JSON ; le modèle rédige la réponse finale à partir de
   ces données (boucle limitée à 4 tours).
4. La réponse revient avec la trace des outils consultés, affichée sous forme de puces dans l'interface,
   et, le cas échéant, la proposition d'action à confirmer.

## Écrire dans l'application : la confirmation obligatoire

Le modèle ne déclenche **jamais** une écriture. Il prépare une proposition :

1. `prepare_reservation` valide la salle, la date et le créneau, puis renvoie une proposition
   (résumé lisible, identifiant opaque, expiration à 10 minutes) sans rien enregistrer.
   `prepare_cancellation` fait de même pour une réservation **de l'utilisateur connecté**.
2. L'interface affiche la proposition avec deux boutons : **Confirmer** et **Annuler**.
3. `POST /api/assistant/actions/{id}/confirm` exécute l'action. À ce moment seulement, toutes les
   règles sont revérifiées : salle existante, date non passée, créneau toujours libre, réservation
   toujours au même propriétaire. La proposition est à usage unique et liée au compte.
4. `DELETE /api/assistant/actions/{id}` abandonne la proposition : rien n'est écrit.

Conséquences de ce choix :

- une réponse du modèle ne peut pas créer deux réservations ni en créer une que l'utilisateur n'a pas vue ;
- une proposition oubliée expire au bout de 10 minutes ;
- un créneau pris entre la proposition et la confirmation renvoie un conflit (HTTP 409) au lieu d'écrire ;
- l'annulation reste limitée aux réservations de l'utilisateur connecté (HTTP 404 pour les autres,
  sans révéler leur existence).

Le créneau s'écrit `HH:MM-HH:MM` (`10h-12h` et `10:00` sont acceptés, la durée par défaut étant de
2 heures, et la proposition affichée montre toujours le créneau exact retenu).

## Garde-fous

- Authentification JWT obligatoire (`/api/assistant/**`).
- Aucune écriture sans confirmation explicite : la seule route qui écrit est
  `POST /api/assistant/actions/{id}/confirm`, appelée par le bouton de l'interface.
- Aucune donnée personnelle envoyée au modèle : ni adresse e-mail, ni nom, ni identifiant de
  réservation. Les propositions sont reliées au compte côté serveur.
- Une proposition par tour de conversation, 5 propositions en attente au maximum par utilisateur,
  expiration au bout de 10 minutes.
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

Sans clé, l'assistant reste dans un état d'échec propre : `GET /api/assistant/status` renvoie
`configured: false`, l'interface affiche un bandeau explicite et `POST /api/assistant/chat` répond
HTTP 503 avec un message qui nomme la variable à définir. Le reste de l'application (salles,
réservations, annulation) continue de fonctionner normalement.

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

## Limite de débit du palier gratuit (à connaître avant une démonstration)

Groq limite le palier gratuit à **8 000 jetons par minute** pour ce modèle. Une question coûte
environ 1 500 jetons par tour (prompt système + 7 définitions d'outils + résultats), et une
réservation en demande 3 : **compter 4 000 à 5 000 jetons par réservation**.

Conséquence pratique : **environ une question par minute**. Deux questions enchaînées en moins
d'une minute renvoient HTTP 429 (« Rate limit reached ... tokens per minute »), que l'application
traduit en **HTTP 503** avec le message « Le service LLM a refusé la requête (HTTP 429) » ; aucune
proposition n'est créée et rien n'est écrit. Il suffit de réessayer 10 à 20 secondes plus tard.

Pour une démonstration devant un jury :

1. poser la question de disponibilité, lire la réponse ;
2. attendre la fin de la minute, puis demander la réservation ;
3. confirmer la proposition (la confirmation n'appelle pas le modèle : elle est immédiate) ;
4. pour l'annulation, attendre encore une minute avant la question.

Mesuré le 22 décembre 2026 avec `openai/gpt-oss-120b` : 1,3 à 1,4 s par réponse complète, choix
d'outil correct sur « salles libres demain à 10h30 », « réserve-moi la salle TP DevOps demain de
10h30 à 12h30 » (check_availability puis prepare_reservation) et « annule ma réservation de demain
à 10h30 » (my_reservations puis prepare_cancellation). Un palier payant supprime cette limite.

## Concurrence : deux confirmations simultanées

La règle « pas de chevauchement » ne suffit pas si elle n'est vérifiée qu'avant l'écriture : deux
requêtes simultanées peuvent la passer toutes les deux. La création est donc sérialisée **par
salle** :

1. `prepare()` valide la salle, la date et le créneau (échec rapide, sans verrou) ;
2. la transaction verrouille la ligne de la salle (`SELECT id FROM rooms WHERE id = ? FOR UPDATE`) ;
3. le chevauchement est **revérifié sous verrou**, puis la réservation est insérée, dans la même
   transaction.

La seconde transaction attend le verrou, puis voit la réservation de la première (READ COMMITTED) et
reçoit un 409. Une proposition est en plus **à usage unique** : elle est retirée atomiquement de la
mémoire avant l'écriture, donc deux clics simultanés donnent un succès et des 404.

### Limite connue : plusieurs répliques

Les propositions en attente sont stockées **en mémoire, par instance**. Avec plusieurs répliques
(le chart Helm en déclare trois), une proposition créée sur un pod ne peut pas être confirmée
depuis un autre : l'utilisateur reçoit « cette proposition n'existe plus » et doit reposer sa
question. Aucune écriture en double n'est possible, la proposition étant à usage unique côté
serveur ; pour un déploiement réellement multi-répliques il faut des sessions collantes ou un
stockage partagé (Redis, table dédiée), ce qui n'est pas fait ici. Les démonstrations sur une
seule instance, les exécutions locales et `docker compose` ne sont pas concernées.

Vérifié par `ConcurrentBookingPostgresTest`, sur un **vrai PostgreSQL** démarré par le test
(`embedded-postgres`, rien à installer) : 8 fils simultanés sur des créneaux tous chevauchants,
5 tours, plus deux confirmations simultanées de propositions qui se chevauchent, plus la même
proposition confirmée par 8 fils. Sans le verrou, 2 à 5 réservations passaient par tour ; avec le
verrou, exactement une. Ce test a aussi révélé un défaut propre à PostgreSQL : `RETURN_GENERATED_KEYS`
y renvoie toute la ligne et non la seule colonne `id` (H2 ne le montre pas) ; l'insert demande
maintenant explicitement la colonne `id`.

## Tests

```bash
mvn test                  # 70 tests (dont 41 sur l'assistant et les créneaux)
cd frontend && npm test   # 36 tests (dont 8 sur la page Assistant)
```

Couvert : exécution des outils et ancrage sur les données réelles, transmission de l'historique,
refus des questions vides, absence de clé, limitation de débit, erreurs HTTP 401/503/429,
affichage de la réponse, des outils consultés et des erreurs dans l'interface.

Couvert pour les actions : une proposition n'écrit rien ; la confirmation crée la réservation une
seule fois ; une proposition ne peut pas être confirmée par un autre compte ; l'expiration est
refusée ; un créneau pris entre-temps renvoie un conflit ; l'annulation ne voit que les réservations
du propriétaire ; une annulation ambiguë demande la salle ; les créneaux sont normalisés et les
chevauchements détectés ; le front affiche la proposition, la confirme, l'abandonne et montre
l'erreur de conflit.

## Exemples de questions

- « Quelles salles sont libres demain à 10h ? »
- « Quelle salle pour 30 personnes avec un projecteur ? »
- « Quelles sont mes réservations ? »
- « Combien de places dans l'Amphi A ? »
- « Réserve-moi une salle de 30 places demain de 10h à 12h » → proposition à confirmer
- « Annule ma réservation de demain à 14h » → proposition à confirmer
