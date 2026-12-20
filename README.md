# FINFLOW

An AI-powered personal finance management platform built with Java 21, Spring Boot and React. FINFLOW helps individuals understand their cash flow, organize expenses, plan savings, track investments and manage recurring financial commitments in a single workspace.

## Features

| Module | Capabilities |
| --- | --- |
| Dashboard | Income, expenses, available cash, savings, net worth, spending charts and daily, weekly, monthly, quarterly and yearly views |
| Transactions | Income and expense CRUD, search, filtering, pagination, statement import, merchant normalization and automatic categorization |
| Budgets | Monthly category budgets, spending comparisons and threshold notifications |
| Savings goals | Contributions, withdrawals, target dates and savings projections |
| Investments | Manual and provider-backed valuations, cards and sortable table, allocation by asset class, holding or sector, return metrics and recoverable deletion |
| Bills & EMIs | Recurring bills, reminders, installment schedules, payment matching and loan prepayments |
| FINFLOW AI | Finance-focused assistant with Gemini, local retrieval-augmented generation, account-specific analysis, voice input and conversation history |
| Reports | downloadable PDF summaries, spending breakdowns, investment performance, financial risks and practical savings guidance |
| Account | JWT authentication, rotating refresh tokens, email OTP password recovery, protected profile updates and notifications |

## Technology stack

- **Backend:** Java 21, Spring Boot 3, Spring Web, Spring Security, Spring Data JPA, Hibernate, Spring Validation, Actuator, Maven and Springdoc OpenAPI.
- **Database:** MySQL 8 and Flyway migrations.
- **Frontend:** React, Vite, JavaScript, Tailwind CSS, React Router, Axios, Recharts, Lucide and pdf-lib.
- **Integrations:** Google Gemini, Spring Mail/Gmail, Ollama and Qdrant for local AI, optional investment data providers.

## Architecture

The React application calls authenticated REST endpoints. Spring Boot controllers delegate business logic to services, which use owner-scoped repositories and MySQL. Flyway manages schema changes. Financial calculations use BigDecimal or integer paise, with server-side account isolation.

```text
frontend/                 React application
  src/components/         Shared UI
  src/pages/              Feature screens
  src/services/           API client
  src/context/            Authentication state
  src/hooks/              Shared hooks
  src/utils/              Formatting, reporting and financial helpers
backend/                  Spring Boot REST API
  src/main/java/com/finflow/
    config/               Application configuration
    controller/           REST endpoints
    dto/                  API request and response models
    entity/               JPA entities
    repository/           Database access
    security/             Authentication and authorization
    service/              Financial and integration logic
  src/main/resources/db/migration/
  src/test/               Backend tests
scripts/                  Optional Windows local launch utilities
outputs/                  Synthetic statement import examples
```

## Getting started

### 1. Prerequisites

- Java 21
- Maven 3.9+
- MySQL 8.0 or 8.4
- Node.js 22.12+ and npm
- Git

Clone the repository and open its root directory.

```powershell
git clone https://github.com/jain-viraj/FINFLOW.git
cd FINFLOW
```

### 2. Create the database

In MySQL Workbench or another MySQL administrative session:

```sql
CREATE DATABASE finflow CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'finflow_app'@'localhost' IDENTIFIED BY 'replace-with-a-local-password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
ON finflow.* TO 'finflow_app'@'localhost';
```

Flyway creates the application tables automatically when Spring Boot starts. Use the same password in the backend settings below.

### 3. Configure and start Spring Boot

Copy the environment example for local reference:

```powershell
Copy-Item .env.example .env
```

Set the following variables in the backend PowerShell terminal. Spring Boot reads process environment variables for database and authentication configuration.

```powershell
$env:FINFLOW_DB_URL = 'jdbc:mysql://localhost:3306/finflow'
$env:FINFLOW_DB_USERNAME = 'finflow_app'
$env:FINFLOW_DB_PASSWORD = '<your database password>'
$secretBytes = New-Object byte[] 32
$authRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$authRandom.GetBytes($secretBytes)
$authRandom.Dispose()
$env:FINFLOW_AUTH_SECRET = [Convert]::ToBase64String($secretBytes)
$env:FINFLOW_SECURE_COOKIE = 'false'
$env:FINFLOW_OPENAPI_ENABLED = 'true'
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:FINFLOW_DEV_OTP = '823417'
mvn -f backend/pom.xml spring-boot:run
```

The development OTP is for local testing. Reuse a securely stored authentication secret across restarts. Keep the backend terminal open.

### 4. Start React

Open a second terminal from the project root.

```powershell
cd frontend
npm ci
npm run dev
```

| Service | Local URL |
| --- | --- |
| Application | http://127.0.0.1:5173 |
| API health | http://localhost:8080/actuator/health |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |

Vite proxies API requests to Spring Boot. For a different backend port, set FINFLOW_API_ORIGIN in the frontend terminal before running Vite.

### Existing Windows installation

If FINFLOW was previously provisioned on this computer, run:

```powershell
.\Start-FINFLOW.cmd
```

The optional launcher uses the existing private runtime under work/, including a prebuilt backend JAR, database configuration and installed services. It opens http://127.0.0.1:5189/dashboard and uses API port 8097. Press Enter in the launcher to stop its web and API processes. For a fresh clone, follow steps 1-4 above. The launcher does not build or provision a new installation.

## Optional integrations

### Gemini AI

Create a key in [Google AI Studio](https://aistudio.google.com/apikey), then add GEMINI_API_KEY to the root .env or the backend environment. Optionally select a model using FINFLOW_GEMINI_MODEL. Gemini is enabled by default in the assistant when configured, with a per-account preference and local fallback. Availability depends on the account's model access, quota and network.

Account-specific amounts are calculated by Java. General finance questions can use Gemini with public educational context. The assistant keeps conversation history, supports voice input and retrieves finance guides through local AI when available. Voice transcription may send recordings to Gemini. Avoid entering or speaking sensitive information into external AI prompts.

### Local AI and RAG

Install Ollama and run the all-minilm and qwen2.5:1.5b models. Start Qdrant privately on port 6333. Spring AI retrieves relevant educational guides from the vector collection. Configuration is available through FINFLOW_AI_OLLAMA, FINFLOW_AI_QDRANT and FINFLOW_AI_MODEL in the environment. The built-in financial guide remains available when optional AI services are unavailable.

### Gmail OTP

Generate a Google app password with two-step verification enabled. Set FINFLOW_SMTP_USERNAME and FINFLOW_SMTP_PASSWORD in the root .env, or supply Spring Mail settings through backend environment variables. Enable email delivery using SPRING_PROFILES_ACTIVE=dev,email and configure FINFLOW_SMTP_HOST=smtp.gmail.com, FINFLOW_SMTP_PORT=587 and FINFLOW_RESET_EMAIL_FROM.

Password reset and phone-number changes send verification codes to the registered email address. Codes expire after five minutes, allow five attempts and have a one-minute resend cooldown. Delivery requires working credentials and SMTP connectivity.

### Investment prices

Manual valuation works without provider credentials. Automatic pricing can use configured Twelve Data daily quotes or Upstox Market Data Feed V3 streaming. Provider account scope, keys and tokens are described in .env.example. For private local testing, FINFLOW_FREE_DAILY_ENABLED=true enables the optional keyless daily snapshot provider when bound to loopback.

Daily closing prices are dated snapshots. Day change is available only with verified provider fields. Missing or stale price data is flagged. Portfolio concentration thresholds and soft-delete retention are configurable. The default retention is 30 days.

## Using FINFLOW

- Register, then add transactions manually or import a statement. CSV and Excel formats and supported text-based PDF statements are accepted. Review the preview before saving. Synthetic CSV examples are available in outputs/.
- Import categorization uses merchant aliases, normalization, learned user rules and optional Gemini classification. Uncertain entries can be reviewed and categorized manually.
- Goal contributions reserve available cash, and withdrawals release it. Transfers are excluded from income and expense totals.
- Bills and EMIs track expected payments and support manual confirmation or automatic recording for fixed recurring payments. FINFLOW does not execute bank payments.
- Select a dashboard period and download a PDF report. Investment period returns use verified historical closing prices or recorded valuations. The optional daily provider saves up to a year of history per linked instrument in the ignored work/market-cache directory and refreshes it periodically. Reports identify the measured dates and show unavailable when a reliable comparison is missing.

## Tests

Run backend unit tests:

```powershell
mvn -f backend/pom.xml test
```

For MySQL integration tests, configure the backend environment to use a disposable test database, then run:

```powershell
$env:FINFLOW_RUN_MYSQL_TESTS = 'true'
mvn -f backend/pom.xml verify
```

Run frontend checks:

```powershell
cd frontend
npm ci
npm test
npm run build
```

Tests cover authentication, OTP, transaction categorization, investment totals and ownership, loan calculations, recurring payments, formatting and source encoding.

## Security and configuration

- Passwords are hashed with BCrypt. Access tokens are short-lived and refresh cookies are HttpOnly with rotation and revocation.
- Private endpoints enforce authentication and account ownership. Cookie-sensitive authentication endpoints use CSRF protection.
- Keep .env, credentials, local database files, logs and generated dependencies out of Git. .env.example documents configuration without real credentials.
- For deployment, use HTTPS, secure cookies, a persistent authentication secret, restricted database credentials and server-side provider secrets. Swagger is disabled by default.
- External pricing and AI availability depend on provider access. Financial guidance is educational and investment returns are based on recorded or provider-supplied values.
