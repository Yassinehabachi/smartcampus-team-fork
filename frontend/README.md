# SmartCampus - Interface web (React)

React + TypeScript + Vite. Pages : connexion, création de compte, tableau de bord,
profil et catalogue protégé des salles.

La page **Salles** charge le catalogue depuis l'API et permet de rechercher par
nom ou équipement, de filtrer par capacité minimale et de sélectionner les
équipements requis.

## Lancer en développement
1. Démarrer le backend (port 8082) : `docker compose up --build -d`
2. `cd frontend && npm install && npm run dev` puis ouvrir http://localhost:5173
   (les appels `/api` sont relayés vers http://localhost:8082 par Vite, donc pas de CORS à configurer).

## Scripts
- `npm run build` : build de production dans `dist/`
- `npm test` : tests (Vitest + Testing Library)

## Sécurité
Le jeton JWT est gardé dans `sessionStorage` (un seul onglet), la session est fermée automatiquement à l'expiration du jeton.
