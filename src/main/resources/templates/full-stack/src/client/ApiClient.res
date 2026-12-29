// Fetch wrapper. `/api/*` is proxied by Vite+ to the Hono backend during dev
// (see vite.config.mjs); in production the same server hosts both.
type response
@send external json: response => promise<'a> = "json"
@val external get: string => promise<response> = "fetch"
@val external fetch: (string, 'opts) => promise<response> = "fetch"

let listUsers = async (): array<Shared.Types.user> => {
  let response = await get("/api/users")
  await response->json
}

let createUser = async (payload: Shared.Api.createUserReq): Shared.Api.createUserRes => {
  let response = await fetch("/api/users", {
    "method": "POST",
    "headers": {"Content-Type": "application/json"},
    "body": JSON.stringifyAny(payload)->Option.getOr("{}"),
  })
  await response->json
}
