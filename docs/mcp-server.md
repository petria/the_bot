# MCP Server

## Overview

Bot-web provides a Model Context Protocol server at `/mcp`.
The server uses stateless Streamable HTTP, so an MCP client does not need
a session or a separate MCP server process. The bot's existing commands,
AI tools, channel operations, and live top counters are available as MCP tools.

Spring Boot does not include an MCP server implementation by itself. This
implementation uses the official Spring AI starter
`spring-ai-starter-mcp-server-webmvc`. The project uses Spring AI 2.0.0, which
matches its Spring Boot 4.1.0 dependency. The newer Spring AI 2.1.1 requires
Spring Boot 4.2.1.

Official sources:

- https://docs.spring.io/spring-ai/reference/tutorials/mcp.html
- https://docs.spring.io/spring-ai/reference/mcp/server/index.html
- https://docs.spring.io/spring-ai/reference/mcp/server/stateless.html
- https://repo1.maven.org/maven2/org/springframework/ai/spring-ai-starter-mcp-server-webmvc/maven-metadata.xml

## Architecture

An MCP request follows these steps:

1. Bot-web checks the bearer token and its scopes.
2. The MCP server returns only the tools allowed by the token in `tools/list`.
3. AI tools use the existing `AiCommandToolRegistry` in bot-engine.
4. Commands use the existing command handler in bot-engine.
5. Live top counters come from `LiveCountEventService` in bot-engine.
6. Bot-web and bot-engine communicate through the existing internal API token.

The MCP `mcp-agent` user is a separate service user. It has no password and
cannot be edited or linked to chat identities through normal user management.
Token scopes determine this user's permissions for each request.

## Administrator prerequisites

Creating, rotating, and revoking tokens requires web administrator privileges.
These operations are available at `/api/web/admin/mcp-tokens`. They use the
normal web login and CSRF protection, not an MCP bearer token.

After creation, the raw token is returned only once. Store it in a secure
password manager. The token file stores only its SHA-256 hash.

Example token creation request from an authenticated administrator session:

```http
POST /api/web/admin/mcp-tokens
Content-Type: application/json

{"name":"read-agent","scopes":["READ"]}
```

The response contains the `token` details and a `rawToken` field. Rotate or
revoke the token by its `id`:

```http
POST /api/web/admin/mcp-tokens/{id}/rotate
DELETE /api/web/admin/mcp-tokens/{id}
```

## Scopes

| Scope | Allowed operations |
| --- | --- |
| `READ` | Read tools, AI tools, live top counters, read-only status, and public channel logs |
| `COMMAND` | `READ` operations plus commands, messages, notification rules, and public channel logs |
| `ADMIN` | All operations, including private logs, users, configuration, channels, Hermes, and media |

`COMMAND` includes `READ` permissions. `ADMIN` includes all permissions. The
default is `READ` if the `scopes` field is empty. `fullControl: true` creates a
token with all scopes.

`READ` and `COMMAND` tokens cannot read the contents of private chat logs.
Private logs, email addresses, and linked chat identities require the `ADMIN`
scope.

Give an agent only the scopes it needs. In particular, reading top counters
does not require an `ADMIN` token.

## Configuration

| Environment variable | Default | Description |
| --- | --- | --- |
| `THE_BOT_WEB_MCP_TOKENS_FILE` | `runtime/data/mcp-tokens.json` | File containing token hashes |
| `THE_BOT_WEB_MCP_AUDIT_FILE` | `runtime/data/mcp-audit.jsonl` | MCP audit log |
| `THE_BOT_WEB_MCP_ACTIONS_FILE` | `runtime/data/mcp-actions.json` | Idempotency state and stored results |
| `THE_BOT_WEB_MCP_TOKEN_TTL_DAYS` | `30` | Validity period for new tokens, in days |
| `THE_BOT_WEB_MCP_ALLOWED_ORIGINS` | empty | Comma-separated allowed Origin values |
| `THE_BOT_WEB_MCP_ALLOWED_HOSTS` | empty | Comma-separated allowed Host values |

Docker Compose uses `/runtime/data` for the token and audit files. The entire
`/runtime` directory is already mounted in the bot-web container.

By default, the server accepts local Host values, same-origin requests, and
the address set by `THE_BOT_WEB_PUBLIC_BASE_URL`. For a remote agent, add the
Host value it uses to `THE_BOT_WEB_MCP_ALLOWED_HOSTS`. For a browser-based MCP
client, also add its exact Origin value to `THE_BOT_WEB_MCP_ALLOWED_ORIGINS`.
The default same-origin check compares the effective port as well as the host
name. Default ports `80` and `443` are normalized.

Example Compose environment:

```yaml
environment:
  - THE_BOT_WEB_MCP_ALLOWED_HOSTS=192.0.2.10
  - THE_BOT_WEB_MCP_ALLOWED_ORIGINS=https://192.0.2.10
  - THE_BOT_WEB_MCP_ACTIONS_FILE=/runtime/data/mcp-actions.json
  - THE_BOT_WEB_MCP_TOKEN_TTL_DAYS=30
```

## MCP client connection

The MCP endpoint is `/mcp`. Every request needs a bearer token and the Accept
headers required by MCP:

```http
POST /mcp
Authorization: Bearer <rawToken>
Content-Type: application/json
Accept: application/json, text/event-stream
```

Example `tools/list` request:

```json
{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}
```

Example top counter request:

```json
{
  "jsonrpc": "2.0",
  "id": 2,
  "method": "tools/call",
  "params": {
    "name": "topCounts.get",
    "arguments": {
      "network": "IRCNet",
      "counterKey": "GLUGGA_COUNT"
    }
  }
}
```

`topCounts.list` returns all known live top counters for the specified network.
`topCounts.get` returns one counter. Both require the `READ` scope.

## Idempotency and audit

`COMMAND` and `ADMIN` tools require `_meta.idempotencyKey`. The key is specific
to the token and tool, can be at most 200 characters long, and cannot be reused
with different arguments.

```json
{
  "jsonrpc": "2.0",
  "id": 3,
  "method": "tools/call",
  "params": {
    "name": "bot.message.send",
    "arguments": {
      "message": "hello",
      "echoToAlias": "#channel"
    },
    "_meta": {
      "idempotencyKey": "unique-request-key"
    }
  }
}
```

A successful execution is stored in `THE_BOT_WEB_MCP_ACTIONS_FILE`. A retry
returns the stored response without running the action again. An in-progress
execution blocks retries so a possible side effect is not repeated. An audit
logging failure does not turn a successful send into a retryable error. Secret
fields are removed from stored responses; email addresses and linked identities
are also removed from non-admin responses.

## Tool coverage

The server provides 41 tools:

- AI and data: `weather.current`, `weather.compare`, `users.search`, `users.get`,
  `dataValues.query`, `dataValues.aggregate`, `dataValues.stats`, `logs.read`,
  `logs.search`, `image.analyze`.
- Status and connections: `bot.status`, `bot.commands.list`, `bot.connections.list`,
  `bot.connections.activity`.
- Live top counters: `topCounts.list`, `topCounts.get`.
- Commands and channels: `bot.command.execute`, `bot.message.send`,
  `bot.channel.topic.set`, `bot.channel.mode.set`, `bot.channel.settings.update`.
- Users: `bot.users.create`, `bot.users.update`, `bot.users.delete`.
- Configuration: `bot.config.get`, `bot.config.update`, `bot.config.apply`.
- Hermes: `bot.hermes.get`, `bot.hermes.update`, `bot.hermes.fallback.update`,
  `bot.hermes.backends.update`.
- Media: `bot.media.get`, `bot.media.update`, `bot.media.text.create`.
- Dynamic AI commands: `bot.aiCommands.get`, `bot.aiCommands.update`,
  `bot.aiCommands.reload`.
- Notifications: `bot.notifications.list`, `bot.notifications.create`,
  `bot.notifications.update`, `bot.notifications.delete`.

Direct MCP commands do not start dynamic AI commands. This avoids a recursive
execution of the agent's own AI call. Commands retain the permission checks
performed in bot-engine.

## Security

- `/mcp` requires a bearer token and does not allow anonymous MCP calls.
- Raw tokens are not stored in the token file or audit log.
- Host and Origin checks prevent DNS rebinding requests.
- Internal engine calls require the existing `THE_BOT_INTERNAL_API_TOKEN` value.
- Token scopes are checked in both bot-web and bot-engine.
- MCP user management responses use the same safe DTO projection as the web
  administrator interface, without internal password or hash fields.
- The audit log records the token ID, tool name, and outcome.
- Idempotency state is stored atomically, and its file is owner-only on POSIX
  systems.

For remote access, use HTTPS and restrict access to token holders. Do not
expose the MCP server without authentication.

## Web admin statistics dashboard

Web administrators can open **MCP Statistics** in the admin navigation. The page
shows recorded tool calls, errors, scope denials, top tools, and activity by
token. Choose 24 hours, 7 days, or 30 days and use **Refresh** to fetch an
updated snapshot. It does not poll automatically.

The dashboard reads the configured MCP audit file and token metadata through
`GET /api/web/admin/mcp-stats?range=24h`. The endpoint requires `web.admin`.
It returns counts and token names, but never raw tokens or audit details.
Time buckets are in UTC. An active token is unexpired and not revoked; this
does not imply that a client is connected. Counts include recorded tool calls
and scope denials, but not failed authentication attempts.

## Tests

Full Maven reactor tests:

```sh
mvn -B test
```

Focused MCP tests:

```sh
mvn -B -pl the_bot_engine -am \
  -Dtest=BotEngineMcpTest,EngineControllerMcpTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

mvn -B -pl the_bot_web -am \
  -Dtest=McpServerIntegrationTest,McpAuthorizationTest,McpTokenServiceTest,McpToolExecutorTest,McpRequestValidatorTest,AdminMcpTokensControllerTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

mvn -B -pl the_bot_engine -am \
  -Dtest=AiCommandToolRegistryTest,ImageAnalysisToolServiceTest,ChatLogAccessServiceTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Frontend tests and build:

```sh
cd the_bot_web/frontend
npm test
npm run build
```

The tests cover token storage and concurrent revocation, scopes, access to
public and private logs, user projection, image size and dimension checks,
Host and Origin ports, idempotency, and audit errors.

## Text file creation

`bot.media.text.create` requires the `COMMAND` or `ADMIN` scope. It stores text
as UTF-8 and returns a public link. The link displays the text in a browser
even when the content contains HTML markup.

```json
{
  "filename": "notes.txt",
  "text": "Notes\nSecond line",
  "announceToChannel": "IRC-HOKANTHEBOT",
  "caption": "New notes"
}
```

`filename` and `text` are required. The filename must end in `.txt`. Spaces
and line breaks in the text are preserved. The tool uses the media store's
existing size limit and retention period. Captions are limited to 1,000
characters. Specify the channel with a configured alias. Omit
`announceToChannel` and `caption` to return only the link to the stored file.

The response contains `url`, `expiresAt`, `announcement`, and
`announceToChannel`. The announcement status is `not_requested`, `sent`, or
`failed`. `sent` means that the bot's send interface accepted the announcement.
If the announcement fails, the file and link remain available. Send the
returned link again with `bot.message.send`. A new `bot.media.text.create` call
creates a new file.
