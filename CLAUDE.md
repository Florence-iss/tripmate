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
- PostgreSQL + Flyway (migrations in `src/main/resources/db/migration`, named `V1__...`, `V2__...`)
- Claude Opus 5.5 via the Anthropic Java SDK, using Anthropic's API with prepaid credits (writes the plan;
  Amazon Bedrock still supported via AI_PROVIDER=bedrock), Google Places
  API (New) (real names, opening hours, photos, city locations), MET Norway Locationforecast (weather, ~9 days; Open-Meteo's
  free daily limit is shared per IP and is always used up on Render), open.er-api.com (local money to SGD)
- Login: Supabase Auth (free tier). The app signs in with Supabase; the backend only checks the login ticket (JWT)
  with Supabase's public keys (Spring Security resource server). The only Supabase secret on the backend is
  `SUPABASE_SECRET_KEY`, used solely to delete a login when its owner deletes their account.
- Hosting: Render free web service (Docker, `render.yaml`, Singapore), database = the Supabase project's PostgreSQL
  (session pooler). Free Render sleeps after 15 min idle. Waking took ~2 min (123 s on 2026-12-14), so the
  Docker image saves the started app's Java classes (Class Data Sharing, practice run at build time, no database)
  and uses only the quick Java compiler: ~25 s instead of ~115 s in a test at a quarter CPU. The website also wakes
  the server as soon as it opens (GET /health) and every 10 min while it's open. Owner prefers non-AWS hosts with
  fixed prices or hard caps.

## Build plan
1. Weeks 1–2: `POST /plan` returns a sample plan (same shape as the prototype); phone app calls it
2. Weeks 3–4: Claude creates the plan as strict JSON; validate it before use
3. Week 5: check every AI place against Google Places; drop places not found; cache in PostgreSQL
4. Week 6: weather + exchange rates
5. Week 7: daily cost estimate worked out in the backend
6. Week 8: login (Supabase Auth), saved trips — done
7. Weeks 9–10: deploy (host to be chosen), monitoring, spending limits, test builds for friends

## Run and test locally
1. `docker compose up -d` — starts PostgreSQL on port 5433
2. `./mvnw test` — runs all tests (the app test needs the database running)
3. `./mvnw spring-boot:run` — starts the API on http://localhost:8080
4. Try it with `plan-request.http` (REST Client extension) or curl

API so far: `POST /plan` with `{country, city, startDate, endDate}` and optional `travelers` (1–12),
`style` (BUDGET/MIDRANGE/COMFORT), `transport` (TRANSIT/TAXI/CAR_WITH_DRIVER/SELF_DRIVE) and `stayAt` (hotel or
area) returns a day-by-day plan. When `stayAt` is found on Google, each day's transport runs hotel → stops → hotel;
if not, the plan says so (`stay.found=false`) and hotel trips aren't counted.
Trips must start today or later (today in UTC−12, so every time zone works), country and city are at most 100
characters each (they go into the Claude prompt), and tests use dates counted from today.
Bad requests get a 400, and a failed AI plan gets a 502, both with a short `{error, details}` body.
Real AI plans need a login (send the Supabase ticket with `POST /plan`) and are capped by `AiUsageLimiter`
(default 5 per user and 30 per app per rolling 24 h, 15 per user and 30 per app on Render; kept in the `ai_usage` table); otherwise the sample plan comes
back with `notice` saying why. A plan is counted before Claude is asked; if Claude turns the request away with an
error status (bad key, 429, 5xx: `AiUnavailableException`, nothing charged) the count is given back. Failures after
Claude answered (checks failed, cut off, timeout, Google down) still count, so the cap keeps protecting the credit.
If Google Places failed recently (refused key, outage), `GooglePlacesClient.isWorking()` says so and real AI plans
are paused (free sample plan with a notice, not counted) instead of paying Claude for a plan that can't be checked;
after 5 minutes one free IDs-only search checks whether Google works again. `GET /health` is for the host's health check.

Packing list: `POST /packing` with `{country, city, startDate, endDate}` (same checks as `/plan`) returns
`mustPack` (Claude, once per city + month, saved in `packing_list_cache` and shared by everyone, so repeats are
free), `weather` (rules on the real forecast) and `essentials` (fixed), plus `mustPackNote` / `weatherNote` when a
group is empty. A new city list needs a login and a city `CityLocator` can find, and is capped separately from
plans (`ai_usage.kind` = PACKING; `AI_PACKING_LIMIT_PER_USER` 10 / `AI_PACKING_LIMIT_PER_APP` 60 per 24 h).
Ticks are kept on the user's device, not in the backend.

Money converter: `GET /rates` (open, free) returns every currency's rate per 1 SGD with its English name and the
countries using it (so the app can search "Japan" or "baht"), when the provider updated them, and the attribution
"Rates by ExchangeRate-API" the app must show. Same cached open.er-api.com rates plans use (one call per 6 h; if a
refresh fails the last rates are kept); 503 if none could be fetched. The app does the maths.

Hotel/place hints: `GET /places/suggest?q=&city=&country=` (open, no login) lists up to 5 hotels, areas and places
within 50 km of the trip's city (centre found free with Open-Meteo) whose name matches what's typed (3+ letters), each
with its address minus the country, for the "Staying at" box. Uses Google Autocomplete (New), which is paid after
10,000 calls a month, so answers are remembered per city + text and at most `PLACE_SUGGEST_LIMIT_PER_DAY` (300) Google
calls a day are made, counted in the `google_daily_usage` table (survives restarts; ~9,300 a month at most). Empty list
when the cap is reached or anything fails. The app credits the list "Google Maps" (Google's terms).

Your own stops (login required): `POST /plan/stops` with `{plan, dayNumber, name}` checks the place on Google like
Claude's stops (found, open for business, open that weekday, not already in the trip), puts it where it adds the
least travel to the day's route at a time between its neighbours (07:00–22:00, 30 min apart), marks it
`addedByYou` (entry fee unknown: 0, the app says "check") and works out the day's cost again from `plan.prices`
(the local unit prices, now sent and saved with every plan; older plans keep their budget with a note).
`POST /plan/stops/remove` with `{plan, dayNumber, order}` removes any stop, Claude's too (a day may end up empty:
then only meals count). Max 8 stops a day. Uncached Google checks are capped at `ADD_STOP_LIMIT_PER_DAY` (50) a day (`google_daily_usage`);
problems come back as `{error}` with 400 (their mistake) or 503 (Google down, cap reached).

Food from home: `GET /food/home?cuisine=&city=&country=` (open) lists up to 6 open restaurants serving the
traveller's home food (e.g. Myanmar) within 40 km of the city, with Google rating, address and place ID. Google's
restaurant search with ratings is paid after 1,000 a month, so each cuisine + city list is kept 30 days in
`home_food_cache` (shared by everyone) and new searches are capped at `HOME_FOOD_LIMIT_PER_DAY` (20) a day. The
cuisine is chosen in the app (kept on the device).

Saved trips (login required, `Authorization: Bearer <Supabase access token>`): `POST /trips` (save a plan),
`GET /trips` (list), `GET /trips/{id}` (open), `PUT /trips/{id}` (replace its plan, e.g. after adding a stop), `DELETE /trips/{id}`. Each user only ever sees their own trips
(owner = the ticket's `sub`); someone else's trip is a 404. Max 100 trips per user. `POST /plan` stays open.

`GET /account/ai-allowance` (login needed, read-only): AI plans and new AI packing lists left for this login
(`AiUsageLimiter.allowance`), and when the next frees up. Limits are a rolling 24 hours, so that's when enough
old uses turn 24 hours old; the app shows it in the traveller's own time under the buttons and the limit notices.

`POST /account/more-plans` (login needed): the "I'd like more AI plans" button under the daily-limit notice;
counted once per person per day as `MORE_PLANS_WANTED` ("Asked for more AI plans" on the admin page), to judge
whether a paid plan is worth building. Nothing about the person is stored.

Admin page (owner only): `GET /admin/check` (204 if this login's `email` is in `ADMIN_EMAILS`, else 403) and
`GET /admin/summary` (`AdminReport`, read-only, free): sign-ups from Supabase's Auth admin API (needs
`SUPABASE_SECRET_KEY`; only dates are read), what people did (AI plans, failed and sample plans, packing lists, saved
trips, places added/removed), estimated spending this month (Claude from `ai_calls`; Google calls by price against
Google's free monthly allowances) and how much of each cap is used now. `UsageStats` keeps the counts the other
tables don't (`daily_stats`, per UTC day, uncapped) and each paid Claude call's tokens and US$ (`ai_calls`, no user
ID); writing them never breaks a request. Counting started with the admin page, so earlier Google calls and costs
are missing. `GET /admin/users` lists every login (email, joined, last login, last active) with their AI plans (24 h,
month, all time), packing lists, saved trips and an estimated cost (their count × the average recorded cost);
`GET /admin/report?days=7|30|90` gives each UTC day's AI, sample and failed plans, packing lists, saved trips,
sign-ups, people active, Claude US$ and Google calls, plus the most planned (`ai_calls.place`) and saved cities.
The website shows them at /admin, /admin/users and /admin/report with their own tabs, linked from the ☰ menu only
for the admin login.

Account deletion (login required; Apple requires it for apps with sign-up): `DELETE /account` deletes the user's
saved trips and `ai_usage` rows, then their Supabase login (`SupabaseAdminClient`, Auth admin API), all in one
transaction — if Supabase fails, nothing is deleted (502). No `SUPABASE_SECRET_KEY` = 503. 204 when done.

Code is in `src/main/java/com/tripmate/tripmate_backend/`, split into `controller/`, `model/`,
`repository/`, `service/` (interfaces) and `service/impl/`. How a plan is made (`PlanServiceImpl`):
1. AI on: Claude drafts places plus a local price list (at `AI_EFFORT` low by default: on 2026-12-12 a 4-day
   plan took ~16 s and US$0.028 at low vs ~33 s and US$0.047 at high, with a few more slips) →
   `GooglePlaceVerifier` looks up every place on Google 8 at a time, drops unreal or closed places and places
   already used earlier in the trip (same Google ID, even under another name), and adds map locations → `PlanDraftValidator` checks it, including that every price is within a
   sensible SGD range (one retry if it fails).
   AI off: `SamplePlanBuilder` makes a placeholder plan in the country's currency.
   With a located hotel (`stayAt` found), `DayOrder` then puts each day's stops farthest from the hotel first and
   nearest last (owner's wish, 2026-12-14), keeping the day's arrival times as slots; a day keeps Claude's order if
   that would send someone to a place that's closed (or closing within 30 min) at its new time, going by Google's
   hours text. Claude is asked for this order too, and added stops reorder the whole day the same way.
2. `DailyCostCalculator` works out each day: entry fees and meals × travellers, transport from real
   distances between stops (taxis/cars shared 4 per car, legs under 1 km walked). Unit prices are Claude's
   estimates (no free real price source), but all maths is done in the backend.
3. `LiveDataEnricher` adds the real forecast and exchange rate.

Each real place with a photo gets `photoPlaceId` and `photoCredit` (which the app must show with the photo, Google's
terms). The photo itself costs a Google call, so it is only fetched when the user taps "Show photo":
`GET /photos/{placeId}` gives a temporary link (never contains our key), only for places in `place_cache`, reuses
a link for 10 minutes and stops at `PHOTO_LIMIT_PER_DAY` (500) Google photo calls per day. Google's photo references
expire, so each tap first asks Google for the place's current photo (free IDs-only Place Details, field `photos`);
the stored `photo_name` only marks that a place has a photo. Photo failures never pause AI plans.
Every Claude call logs its tokens and estimated US$ cost ("Claude plan for Kyoto (3 days): … ≈ US$…"), and each
AI plan logs where its time went ("AI plan for kyoto attempt 1: Claude 16.2 s, Google checks 1.4 s").

## Settings and secrets
- Local secrets go in `.env` (git-ignored, loaded by `application.properties`), never in code.
- `AI_ENABLED` (default false = free sample plan), `ANTHROPIC_API_KEY`, `GOOGLE_PLACES_API_KEY`
  (empty = places not checked), `AI_PROVIDER` (`anthropic` default, or `bedrock` with `TRIPMATE_AWS_PROFILE`),
  `AI_MODEL` (empty = Claude Opus 5.5), `AI_EFFORT` (low default; medium/high/xhigh/max think longer; empty = model's own), `SUPABASE_URL` (empty = login off, /trips answers 401),
  `SUPABASE_SECRET_KEY` (sb_secret_..., empty = DELETE /account answers 503),
  `ADMIN_EMAILS` (who may open the admin page; empty = nobody), `AI_LIMIT_PER_USER` / `AI_LIMIT_PER_APP`, `AI_PACKING_LIMIT_PER_USER` / `AI_PACKING_LIMIT_PER_APP`, `PHOTO_LIMIT_PER_DAY`, `PLACE_SUGGEST_LIMIT_PER_DAY`, `ADD_STOP_LIMIT_PER_DAY`, `HOME_FOOD_LIMIT_PER_DAY`, `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`, `PORT`.
- Online secrets live only in Render's dashboard (`sync: false` in `render.yaml`); `.dockerignore` keeps `.env` out of images.
- Every real AI plan costs money: keep AI_ENABLED=false unless testing real plans.
- Tests never call real Claude, Google or the weather/rate services; they use fakes.

## Rules
- Never trust AI output directly: always confirm places and prices against real data.
- Keep API keys and passwords out of the code: use environment variables.
- The owner (Florenz) prefers simple, plain-English explanations.
