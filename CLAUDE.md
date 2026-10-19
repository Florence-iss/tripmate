# TripMate backend

TripMate is a phone app (iPhone + Android) that turns "country + city + dates" into a
day-by-day trip plan: places in a good order, opening hours, entry fees, limits
(closed days, dress codes), weather, things to bring, must-try local food, car rental
(with driver / self-drive) and a daily budget (entry + food + transport) in local
money and SGD.

This folder is the **backend API**. The phone app is built separately with
React Native (Expo) and calls this API.

## Stack
- Java 21, Spring Boot 4.1, Maven (`./mvnw`)
- Spring Web MVC, Spring Data JPA, Validation
- PostgreSQL + Flyway (migrations in `src/main/resources/db/migration`, named `V1__init.sql`, `V2__...`)
- Later: Claude on AWS Bedrock (writes the plan), Google Places API (real hours, fees,
  photos), Open-Meteo (weather), a currency API (local money to SGD), AWS Cognito (login),
  deploy to AWS App Runner or ECS with RDS PostgreSQL

## Build plan
1. Weeks 1–2: `POST /plan` returns a sample plan (same shape as the prototype); phone app calls it
2. Weeks 3–4: Bedrock creates the plan as strict JSON; validate it before use
3. Week 5: check every AI place against Google Places; drop places not found; cache in PostgreSQL
4. Week 6: weather + exchange rates
5. Week 7: daily cost estimate worked out in the backend
6. Week 8: Cognito login, saved trips
7. Weeks 9–10: deploy to AWS, monitoring, spending limits, test builds for friends

## Run and test locally
1. `docker compose up -d` — starts PostgreSQL on port 5433
2. `./mvnw test` — runs all tests (the app test needs the database running)
3. `./mvnw spring-boot:run` — starts the API on http://localhost:8080
4. Try it with `plan-request.http` (REST Client extension) or curl

API so far: `POST /api/plans` returns a sample day-by-day plan (`sampleData: true`).
Code lives in `src/main/java/com/tripmate/tripmate_backend/plan/`.

## Rules
- Never trust AI output directly: always confirm places and prices against real data.
- Keep API keys and passwords out of the code: use environment variables.
- The owner (Florenz) prefers simple, plain-English explanations.
