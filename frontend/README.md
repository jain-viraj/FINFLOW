# FINFLOW frontend

Install dependencies with `npm ci` and start Vite with `npm run dev`. Open http://127.0.0.1:5173.

Vite proxies `/api` to Spring Boot at `http://127.0.0.1:8080`. Set `FINFLOW_API_ORIGIN` in the Vite process environment to override it locally. `npm run build` generates the deployable files in `dist`. Host them behind the same origin as the API and route non-API paths to `index.html`.
