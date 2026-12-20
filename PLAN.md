# FINFLOW original development roadmap

| Phase | Deliverable | Verification |
| --- | --- | --- |
| 1 | Java 21 Spring Boot foundation, MySQL/Flyway, identity persistence, security defaults and OpenAPI | Clean migration, Hibernate schema validation, health check and deny-by-default test |
| 2 | Registration, login, JWT access, rotating refresh sessions, logout and email OTP password reset | Validate account uniqueness, token replay handling, authorization and OTP expiry, resend and attempt limits |
| 3 | React/Vite shell, auth pages and protected dashboard backed by the REST API | Verify auth redirects, recovery routes, empty states, responsive navigation and authenticated API access |
| 4 | Transaction CRUD, filters, search, pagination, dashboard summaries and charts | Verify ownership, date boundaries, sorting and decimal totals against stored transactions |
| 5 | Monthly category budgets and threshold alerts | Verify previous-month comparisons and threshold deduplication |
| 6 | Goals, contributions and savings projections | Verify contribution consistency and progress at target dates |
| 7 | Investment holdings and manual market values | Verify allocation, returns and zero-cost handling |
| 8 | FINFLOW AI with persisted conversations and server-calculated financial context | Verify authenticated context isolation, provider failure handling and conversation history |
| 9 | Reports, notifications, profile and security settings | Verify preferences, reports, password changes and reminders |
| 10 | End-to-end verification, security review and deployment documentation | Run clean database setup, Maven and Vite builds, API tests and responsive browser checks |

MySQL owns uniqueness and foreign-key constraints. Flyway owns schema changes. Financial records will use owner-scoped queries and `DECIMAL`/`BigDecimal` values. Database and HTTP boundaries will use UTC for instants and date-only types for financial dates. Add each module's migration and JPA model with its implementation.

Phase 2 will use short-lived bearer access tokens and opaque refresh tokens stored as hashes in MySQL and delivered via HttpOnly cookies. Refresh, logout and other cookie-sensitive operations will enforce CSRF protection. The frontend will keep access tokens in memory. Password recovery will use expiring, attempt-limited OTP challenges and a short-lived, single-use reset grant. Provider credentials stay on the server.

Each phase update should list changed files, run and test commands, verified behavior and remaining work.
