# FINFLOW

FINFLOW uses a Java 21 and Spring Boot 3 backend with MySQL persistence, authentication and API documentation. See [PLAN.md](PLAN.md) for the ten-phase roadmap.

## Requirements

- Java 21
- Maven 3.9+
- MySQL 8.0 or 8.4
- Node.js 22.12+ for the Vite frontend

FINFLOW uses Spring Boot 3.5.16, the final public OSS release on the requested 3.5 line. Spring lists commercial support for that line. [Spring Boot release notes](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/)

## Set up MySQL

Run these statements in a local MySQL administrative session. Substitute a strong local password and use the same value in the application environment.

```sql
CREATE DATABASE finflow CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'finflow_app'@'localhost' IDENTIFIED BY 'replace-with-a-local-password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
ON finflow.* TO 'finflow_app'@'localhost';
```

Flyway applies the schema at startup and Hibernate validates it. The combined account above is for local development. In deployment, configure separate Flyway credentials using Spring Boot's `SPRING_FLYWAY_USER` and `SPRING_FLYWAY_PASSWORD`, and grant the runtime account only data access required by the application.

## Run locally

From the repository root in PowerShell, set the variables shown in [.env.example](.env.example). Spring Boot reads these process environment variables directly.

```powershell
$env:FINFLOW_DB_URL = 'jdbc:mysql://localhost:3306/finflow'
$env:FINFLOW_DB_USERNAME = 'finflow_app'
$env:FINFLOW_DB_PASSWORD = '<your local database password>'
$env:FINFLOW_OPENAPI_ENABLED = 'true'
$secretBytes = New-Object byte[] 32
$authRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$authRandom.GetBytes($secretBytes)
$authRandom.Dispose()
$env:FINFLOW_AUTH_SECRET = [Convert]::ToBase64String($secretBytes)
$env:FINFLOW_SECURE_COOKIE = 'false'
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:FINFLOW_DEV_OTP = '823417'
mvn -f backend/pom.xml spring-boot:run
```

- Health check at [localhost:8080/actuator/health](http://localhost:8080/actuator/health)
- Swagger UI at [localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- OpenAPI JSON at [localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs)

Swagger is disabled by default. For browser clients, serve the frontend and API through the same origin. In production, use HTTPS, leave secure cookies enabled, and generate and persist a distinct random authentication secret.

In a second terminal, run the React frontend:

```powershell
Set-Location frontend
npm ci
npm run dev
```

Open [FINFLOW](http://127.0.0.1:5173). To verify the full path, register an account, add income and expenses, select a period on the dashboard, and create a budget for an expense category. Notifications appear when spending reaches 80% and 100% of the limit. Currency is INR and the default reporting timezone is Asia/Kolkata.

For subsequent starts, reuse the same database password and authentication secret. Stop any previous backend instance before changing database credentials or switching the process on the same port.

If a development port is occupied, set `SERVER_PORT` in the backend terminal and point the frontend terminal's `FINFLOW_API_ORIGIN` at that port. To select a different frontend port, pass `--port` to Vite, for example `npm run dev -- --port 5174`.

## Savings goals

Open **Goals** to reserve starting savings or add a contribution from available cash. **Withdraw** returns savings to available cash. Deleting a goal releases its remaining savings. View transfers under **Transactions → Goal transfers**. Transfers affect neither income nor expenses. Total wealth here includes available cash and goal savings, with portfolio values tracked separately. V10 reserves existing goal savings once, so a negative available balance can indicate that existing goals exceed recorded cash.

## Profile changes

From **Profile**, edit your username or start a phone-number change. Use the new username for future sign-ins. FINFLOW sends the phone verification code to the registered email and saves the new number only after verification. The code expires in five minutes, allows five attempts, and can be requested again after one minute.

## Investment portfolio

Open **Investments** to record stocks, mutual funds, SIPs, gold, fixed deposits, real estate, and other assets. For an NSE or BSE listed holding, choose **Automatic**, find the company by name or symbol, and select the listing before entering cost and quantity. Spring Boot subscribes to Upstox Market Data Feed V3 in LTPC mode and pushes updates to the Investments page and dashboard over an authenticated event stream. FINFLOW calculates position value from the latest traded price and quantity. If the socket disconnects, FINFLOW reconnects and uses periodic REST quotes in the meantime. Check the last-trade timestamp to distinguish recent prices from older ones.

For a free, private localhost preview, set `FINFLOW_FREE_DAILY_ENABLED=true` and `SERVER_ADDRESS=127.0.0.1` in Spring Boot. The automatic stock picker then uses TejHQ's keyless NSE/BSE snapshots and displays the closing price with its trading date. No signup or key is required. Keep this option off for shared or commercial deployments. [TejHQ data terms](https://tejhq.dev/data-terms)

For automatic **daily closing prices**, set `FINFLOW_TWELVE_DATA_USERNAME` to your FINFLOW username and `FINFLOW_TWELVE_DATA_API_KEY` to a server-side API key with NSE/BSE coverage, then restart Spring Boot. The Investments page shows the exchange trading date for each published close. FINFLOW checks a small batch of linked listings each minute and rechecks each listing at most once every 15 minutes. Provider publication times can vary. [Twelve Data India coverage](https://twelvedata.com/exchanges?country=India)

For Upstox streaming, set `FINFLOW_UPSTOX_USERNAME` to your FINFLOW username and `FINFLOW_UPSTOX_ACCESS_TOKEN` to a read-only Upstox Analytics Token in the Spring Boot environment, then restart the backend. Both providers are scoped to their configured FINFLOW accounts for private use. If both are configured for the same account, the picker uses Twelve Data for new selections. Existing Upstox-linked holdings keep their feed. [Upstox Analytics Token setup](https://upstox.com/developer/api-documentation/analytics-token/) · [Upstox API usage policy](https://upstox.com/developer/api-documentation/api-usage-policy/)

Existing manual holdings keep their values until you switch them to automatic pricing. Fixed deposits, property, physical gold, and mutual funds without an exchange-listed instrument can use manual valuations. If a linked holding has no quote, FINFLOW marks it unavailable, shows the total of priced holdings, and withholds portfolio profit and return until all holdings have values. Return percentage is also unavailable when invested capital is zero.

## Authentication API

Call `GET /api/auth/csrf` first. Send the returned header name and token with each auth POST, and preserve cookies across requests. Registration and login return a 10-minute bearer token and set a 30-day HttpOnly refresh cookie. Send the bearer token to `GET /api/auth/me`. Refresh rotates the cookie and issues a new bearer token. Logout and successful password reset revoke active sessions. Keep the bearer token in memory.

Password recovery starts with the registered email address. Send `email` to `POST /api/auth/forgot-password`, then `email` and `otp` to `POST /api/auth/verify-otp`. Verification exchanges the code for a single-use reset token for `POST /api/auth/reset-password`. OTPs expire in five minutes, have a one-minute resend cooldown, and allow up to five attempts.

For local Gmail delivery, open the project root `.env` and enter `FINFLOW_SMTP_USERNAME` and `FINFLOW_SMTP_PASSWORD` (the Google app password). The backend reads these settings on the next OTP request when the Spring Mail environment is not configured. Alternatively, use `Restore-GmailConfig.cmd` from the Windows account that saved the previous encrypted Gmail credential. The file is ignored by Git and contains plaintext secrets. For deployment, set `FINFLOW_SMTP_HOST`, `FINFLOW_SMTP_PORT`, `FINFLOW_SMTP_USERNAME`, `FINFLOW_SMTP_PASSWORD`, and `FINFLOW_RESET_EMAIL_FROM` in the backend environment. Port 587, SMTP authentication, and required STARTTLS are the defaults. Restart Spring Boot with the `prod` profile in deployment or `dev,email` when testing delivery locally. The `dev` profile alone uses `FINFLOW_DEV_OTP` without emailing. The backend sends only to the email stored on the matching FINFLOW account.

## Test the backend

Point the same database environment variables at a disposable MySQL database with the grants above. Test startup applies the Flyway migration.

```powershell
$env:FINFLOW_RUN_MYSQL_TESTS = 'true'
mvn -f backend/pom.xml verify
```

The integration suite covers the MySQL schema, health, OpenAPI, identity storage, CSRF, registration, login, refresh rotation and replay, logout, development OTP recovery, owner-scoped transactions, goals and investments, dashboard totals, budget threshold notifications, goal contributions, and investment valuations and returns. From `frontend`, run `npm run build` to verify that the React client builds.

## Remaining phases

Phases 8–10 cover FINFLOW AI, reports, additional notifications, editable profile and security settings, and final verification.

### Import bank transactions

Open **Transactions → Import statement** and choose a CSV, XLSX, XLS or supported text-based PDF. Common layouts open in preview automatically. If dates are ambiguous, choose the format shown in your statement. Use **Adjust import settings** to correct column mappings or choose row ranges. Each save supports up to 1,000 transactions.

Excel and PDF uploads use the authenticated Spring Boot import endpoint. PDFs support the tested YES Bank transaction table and validate consecutive balances. Review extracted descriptions and dates before confirming. Scanned or encrypted PDFs are rejected. The server stores pending previews for up to one day (expired previews are removed when the account next uploads) and clears their contents on confirmation. The raw uploaded file is not retained. The existing CSV browser mapping remains available. Import batches and unique row fingerprints are recorded from migration V12 onward.

FINFLOW automatically categorizes valid transactions on the server using the rules seeded by V16 and V17. The classifier identifies the counterparty in bank descriptions containing From and To fields, normalizes merchant aliases and payment gateway suffixes, and suggests unambiguous single-character matches for longer merchant names. The preview shows the category, classification and source. Unrecognized merchants remain Miscellaneous and are flagged for review without blocking the import. To teach FINFLOW a new category, edit a saved transaction, select a different category and enable the merchant rule option. You can also update matching existing miscellaneous transactions. The **Categorize miscellaneous** button applies recognized rules to existing records belonging to the signed-in account. Recognized merchant refunds reduce net spending, and explicit own-account transfers are excluded from income and expense totals while preserving the physical cash movement.

Gemini merchant classification is enabled by default when a Gemini key is configured and can be disabled with `FINFLOW_CATEGORIZATION_LLM_ENABLED=false`. Only isolated eligible merchant tokens from business-marked descriptions are submitted. UPI handles, account details, and ambiguous personal names are excluded. Uncertain or unavailable responses remain Miscellaneous.

Transactions save as a single database batch after validation and confirmation. An identical batch cannot be submitted twice. Review overlapping statement periods before importing a second export.

## Windows desktop launch with saved credentials

Double-click `Start-FINFLOW.cmd` from the Windows account that saved the Gmail app password and Gemini key. This launcher uses the existing local installation under `work/`, including the packaged `finflow-assistant.jar`, database and runtime settings. It requires Java 21, Node, installed frontend dependencies and MySQL 8. It does not rebuild the jar.

The launcher reuses the local database on port 33326 and starts a dedicated Spring Boot process on port 8097. SMTP delivery is checked when requested, so temporary mail outages do not prevent startup. It opens http://127.0.0.1:5189/dashboard. Use this tab for Gemini and OTP. The development server on 5188 uses a separate backend. Keep the launcher open and press Enter to stop its frontend and backend. If startup fails, inspect `work/desktop-api.log` and `work/desktop-api.err` locally.

Windows encryption ties the saved files to the original account. If you need to replace a Gemini key, use the masked prompt described below. Never paste a key into the script source.

## FINFLOW AI

Open **FINFLOW AI** from the dashboard sparkle button. The authenticated endpoints are GET and POST `/api/assistant`. POST accepts a JSON object with a `question` string of 1–600 characters and optional `useGemini` boolean (default false). MySQL keeps one conversation per account and the UI loads the latest 30 exchanges. An answer is a snapshot at the time you asked. Ask again to refresh the figures.

### Optional Gemini for financial education

For local development, open the repository root `.env` alongside README.md. Set `GEMINI_API_KEY=` followed by your key on the same line and save. The server reads the file on demand. Return to the chat tab or refresh. The key is stored as plain text and ignored by Git. Never share this file. The backend process environment takes precedence, followed by this file, then the encrypted Windows credential. The PowerShell save command below is an optional alternative.

1. Sign in at [Google AI Studio](https://aistudio.google.com/apikey). Select a free-tier project without billing and create a key. Check [pricing](https://ai.google.dev/gemini-api/docs/pricing) and [data terms](https://ai.google.dev/gemini-api/terms).
2. From the repository root in Windows PowerShell run `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Save-GeminiKey.ps1`. Paste the key only at the masked prompt. Windows DPAPI encrypts it for the current Windows account in `%USERPROFILE%\.finflow\gemini.dpapi`. Run the same command to rotate it. The backend reads this file on demand. A backend environment variable `GEMINI_API_KEY` takes precedence and works on other operating systems. Never use a Vite variable. The default model is `gemini-3.5-flash-lite` and can be overridden with `FINFLOW_GEMINI_MODEL`.
3. Refresh the dashboard, open the assistant and select **Use Gemini for general finance questions**. Ask **What is a candlestick pattern?** Look for **Gemini · Financial education**. GET `/api/assistant/gemini` checks key availability only. A rejected key, quota limit or timeout triggers local fallback. All signed-in accounts on this instance share the same provider quota.
4. Only opt in for non-sensitive educational questions. Google may review submitted text. A filter keeps common account queries local but cannot detect all personal details. The Gemini request contains the current question and public guide context, never retrieved account data or chat history. The browser remembers the choice per FINFLOW account until you turn it off or clear site data.

Java reads the signed-in account’s transactions, current cash, budget limits, savings goals and investment totals. Spending defaults to this month. Ask for today, this week, this month, last month, this quarter or this year. Portfolio and goal values are current snapshots. A short follow-up such as “What about last month?” reuses the preceding topic.

### Local AI setup

1. Run Ollama on loopback port 11434. Run `ollama pull all-minilm` and `ollama pull qwen2.5:1.5b` on that instance.
2. Start a local Qdrant server on loopback port 6333. With Docker, use `docker run --name finflow-vectors -p 127.0.0.1:6333:6333 -v finflow-vectors:/qdrant/storage qdrant/qdrant`. For subsequent launches use `docker start finflow-vectors`.
3. Start MySQL, Spring Boot and Vite as above. The Windows portable installations in this workspace can be restarted using `./start-local-ai.ps1` from the project root. The portable binaries and model weights live under ignored `work/` and are machine-local.
4. Ask “Explain SIPs in simple terms”. A Local AI label identifies a generated answer. The FINFLOW guide label identifies an excerpt when generation is unavailable, busy or fails output checks. Run the Maven suite with `FINFLOW_TEST_LOCAL_AI=true` to exercise both services.

Spring AI embeds the built-in finance guides and queries the versioned Qdrant collection with cosine similarity. Only guide vectors and numeric identifiers are persisted there. Guide titles identify the internal source. Personal figures are returned separately by Java. For guidance requests, the question and relevant account summary may be processed by the local model. Keep FINFLOW_AI_OLLAMA and FINFLOW_AI_QDRANT pointed at trusted private endpoints. FINFLOW_AI_MODEL selects the local chat model. The assistant has read-only access to financial records. Its topic filter and spending analysis use rules and can miss ambiguous requests.

The assistant can retrieve up to 20 recent transactions within a period, up to 20 holdings, recent transfers and alerts. Try "How much did I spend on food in November 2026?" General finance answers beyond the indexed topics use the local model and have no live market or regulatory feed.

The hedge fund and gold comparison explanations use the [Investor.gov hedge fund overview](https://www.investor.gov/introduction-investing/investing-basics/investment-products/private-investment-funds/hedge-funds), [AMFI SIP explainer](https://www.amfiindia.com/investor/become-mf-distributor?zoneName=sip) and [FINRA precious metals bulletin](https://syndication.finra.org/content/investor-bulletin-10-things-ask-buying-physical-gold-silver-or-other-metals).
### Financial PDF reports

Use **Download PDF** on the dashboard after selecting Today, Week, Month, Quarter or Year. The report includes period cash flow, spending allocation, cash and goal balances, investment cost and latest value, period performance by holding, risks and practical next steps. Current monthly budgets and current goal balances are labelled separately from the selected transaction period.

Period growth uses observed opening and closing valuations of comparable holdings. Supported automatically priced equities use the existing provider's historical closing prices, and manual and other linked holdings use the valuation history stored from V14 onward. Newly purchased assets show since-purchase change separately. Missing observations are shown as unavailable. The comparable-holder rate is a value-weighted price/valuation change on covered current holdings and excludes dividends, fees, tax, changes in position size and sold assets.
# Bills & EMIs

FINFLOW tracks recurring payments using a shared occurrence engine. It does not initiate payments or connect to a bank. The Bills & EMIs workspace supports fixed and variable bills, reminders, pause/resume/end, reducing-balance loans, individual installment confirmation, and principal prepayments. Amounts in the new tables use integer paise. Existing financial transactions continue using exact decimal rupees.

Select **Remind me** to record a payment manually, or **Automatically record on due date** to track a fixed payment as an assumed transaction. Verify auto-recorded charges against your statement. Import preview reconciles recognizable debits with expected occurrences and asks for confirmation on ambiguous matches. Variable amounts require confirmation or a matched imported debit. Older start dates (more than 12 months) require explicit backfill confirmation. Recurring dates are anchored to the selected day, including short months.

Flyway V18–V20 add recurring payments, occurrences, loans, amortization schedules, prepayments and matching indexes. The account-row lock and unique occurrence key `(recurring_id, due_date)` make catch-up safe across multiple instances without an additional scheduler lock. The same processor runs daily, on login and dashboard access. Loan first due dates occur on the selected EMI day strictly after origination. Processing fees are informational; record an actual fee transaction separately when paid. Prepayments apply only after due installments are settled, preserving paid history.

The dashboard now shows tracked net worth (cash including reserved goal savings plus priced investments less outstanding loan principal), upcoming commitments, current monthly EMI and the EMI-to-income ratio. Existing cash balances and goal reservations are unchanged by the migration. Budget actuals derive from linked transactions; unpaid commitments are shown separately. Reports split loan principal and interest paid during the selected period.

Run `mvn test` in `backend` for the unit tests. Set `FINFLOW_RUN_MYSQL_TESTS=true` with a test MySQL configuration to enable the integration suite. The tests use temporary accounts and clean them up after execution.

# Investment portfolio presentation

The Investments page supports cards and a sortable table, remembered per account, name/symbol search, asset filtering, and portfolio allocation by class, holding or user-entered sector. Filtered subtotals use the same invested/value/profit/return definitions as the existing portfolio, with integer-paise arithmetic in the client. The full allocation uses all active priced holdings. Missing prices retain the existing partial-valuation behavior.

Average buy price and manual unit value are derived from recorded amounts and units. Day change uses a verified previous close from the corresponding provider quote, and is unavailable for manual valuations, missing provider fields or stale prices. Price age uses weekdays and the displayed valuation timestamp; no exchange holiday calendar is assumed. Configure the age, concentration and deleted-holding retention thresholds with the three `FINFLOW_INVESTMENT_*` settings in `.env.example`.

Migration V21 adds optional symbol and sector fields plus `deleted_at`. Removed holdings are excluded from active totals, quote subscriptions and reports. Restore them from the Recently deleted section during the 30-day default retention period. A daily cleanup removes expired holdings and their valuation history. `npm test` in `frontend` runs the investment calculation and filtering tests.
