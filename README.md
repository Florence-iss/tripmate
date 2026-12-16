https://github.com/user-attachments/assets/d45f681c-7682-4cf7-be1f-235534e9b8d7

# TripMate: AI travel planner

Tell TripMate where and when you're going, and it plans every day of your trip: places to visit,
local food, entry fees, opening hours, weather and a budget for each day.

**Try it free: [tripmate-app.expo.app](https://tripmate-app.expo.app)**

| | |
|---|---|
| **Live app** | [tripmate-app.expo.app](https://tripmate-app.expo.app) |
| **Backend (this repo)** | Java 21 · Spring Boot · PostgreSQL · Claude API · Google Places API |
| **App code** | [github.com/Florence-iss/tripmate-app](https://github.com/Florence-iss/tripmate-app) (React Native · Expo · TypeScript) |
| **Login and hosting** | Supabase Auth · Render (Docker) · Expo Hosting |

## What it does
- Day-by-day plans with real places: the AI suggests each place, then it is checked on Google Places for its
  real name, opening hours and photos
- Entry fees, opening hours and tips for each place, such as dress codes for temples
- A budget for each day and for the whole trip (entry, food and transport) in local money and SGD
- The weather forecast for each day
- Local food to try and a packing list based on the city, month and weather
- A money converter with live exchange rates
- Add your own stops, and save your trips to your account

## Tech stack
- **Backend (this repo):** Java 21, Spring Boot, Spring Data JPA, PostgreSQL + Flyway
- **AI:** Claude API (Anthropic Java SDK)
- **Data:** Google Places API, MET Norway weather, open.er-api.com exchange rates
- **App:** React Native (Expo), web version at [tripmate-app.expo.app](https://tripmate-app.expo.app)
- **Login:** Supabase Auth
- **Hosting:** Render (Docker)

## Run locally
1. `docker compose up -d`: starts PostgreSQL on port 5433
2. `./mvnw test`: runs the tests (they use fake AI, Google, weather and rate services, so they cost nothing)
3. `./mvnw spring-boot:run`: starts the API on http://localhost:8080

Keys and passwords are read from environment variables (or a local `.env` file, which is never committed).
