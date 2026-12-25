# MCP-palvelin

## Yleiskuva

Bot-web tarjoaa Model Context Protocol -palvelimen osoitteessa `/mcp`.
Palvelin käyttää stateless Streamable HTTP -liikennettä, joten MCP-asiakas ei tarvitse
istuntoa tai erillistä MCP-palvelinprosessia. Botin nykyiset komennot, AI-työkalut,
kanavatoiminnot ja live-top-laskurit ovat käytettävissä MCP-työkaluina.

Spring Boot ei itsessään sisällä MCP-palvelimen toteutusta. Toteutus käyttää virallista
Spring AI -starteria `spring-ai-starter-mcp-server-webmvc`. Projekti käyttää Spring AI
2.0.0 -versiota, joka vastaa Spring Boot 4.1.0 -riippuvuutta. Uudempi Spring AI 2.1.1
vaatii Spring Boot 4.2.1 -version.

Viralliset lähteet

- https://docs.spring.io/spring-ai/reference/tutorials/mcp.html
- https://docs.spring.io/spring-ai/reference/mcp/server/index.html
- https://docs.spring.io/spring-ai/reference/mcp/server/stateless.html
- https://repo1.maven.org/maven2/org/springframework/ai/spring-ai-starter-mcp-server-webmvc/maven-metadata.xml

## Arkkitehtuuri

MCP-pyyntö kulkee seuraavasti:

1. Bot-web tarkistaa bearer-tokenin ja tokenin laajuudet.
2. MCP-palvelin palauttaa vain tokenin sallimat työkalut `tools/list`-pyynnössä.
3. AI-työkalut ohjataan olemassa olevaan `AiCommandToolRegistry`-toteutukseen bot-enginessä.
4. Komennot ohjataan olemassa olevaan komentokäsittelyyn bot-enginessä.
5. Live-top-laskurit haetaan `LiveCountEventService`-palvelusta bot-enginessä.
6. Bot-web ja bot-engine keskustelevat olemassa olevalla sisäisellä API-tokenilla.

MCP:n `mcp-agent`-käyttäjä on erillinen palvelukäyttäjä. Sillä ei ole salasanaa, eikä sitä
voi muokata tai liittää chat-identiteettejä tavallisessa käyttäjähallinnassa. Tokenin
laajuudet muuttavat käyttäjän oikeudet pyynnön aikana.

## Järjestelmänvalvojan esitiedot

Tokenien luonti, kierto ja mitätöinti vaativat web-admin-oikeudet. Nämä toiminnot ovat
olemassa osoitteessa `/api/web/admin/mcp-tokens`. Ne käyttävät tavallista web-kirjautumista
ja CSRF-suojausta, eivät MCP-bearer-tokenia.

Luonnin jälkeen raaka token palautetaan vain kerran. Tallenna se turvalliseen
salasanojen hallintaan. Token-tiedostossa säilytetään vain SHA-256-tiiviste.

Esimerkki tokenin luontipyynnöstä kirjautuneelle admin-istunnolle:

```http
POST /api/web/admin/mcp-tokens
Content-Type: application/json

{"name":"read-agent","scopes":["READ"]}
```

Vastaus sisältää `token`-tiedot ja `rawToken`-kentän. Tokenin voi kiertää tai mitätöidä
sen `id`-arvolla:

```http
POST /api/web/admin/mcp-tokens/{id}/rotate
DELETE /api/web/admin/mcp-tokens/{id}
```

## Laajuudet

| Laajuus | Sallitut toiminnot |
| --- | --- |
| `READ` | Luku-työkalut, AI-työkalut, live-top-laskurit, lukutilat ja julkisten kanavien lokit |
| `COMMAND` | `READ`-toiminnot sekä komennot, viestit, ilmoitussäännöt ja julkisten kanavien lokit |
| `ADMIN` | Kaikki toiminnot, mukaan lukien yksityiset lokit, käyttäjät, konfiguraatio, kanavat, Hermes ja media |

`COMMAND` sisältää `READ`-oikeudet. `ADMIN` sisältää kaikki oikeudet. Oletus on
`READ`, jos scopes-kenttä on tyhjä. `fullControl: true` luo tokenin kaikilla laajuuksilla.

`READ`- ja `COMMAND`-tokenit eivät voi lukea yksityisten chat-lokien sisältöä.
Yksityiset lokit, sähköpostiosoitteet ja liitetyt chat-identiteetit vaativat `ADMIN`-laajuuden.

Suositus on antaa agentille vain tarvittavat laajuudet. Erityisesti `ADMIN`-token ei ole
tarpeen pelkkään top-laskurien lukemiseen.

## Konfiguraatio

| Ympäristömuuttuja | Oletus | Kuvaus |
| --- | --- | --- |
| `THE_BOT_WEB_MCP_TOKENS_FILE` | `runtime/data/mcp-tokens.json` | Token-tiivisteiden tiedosto |
| `THE_BOT_WEB_MCP_AUDIT_FILE` | `runtime/data/mcp-audit.jsonl` | MCP-audit-loki |
| `THE_BOT_WEB_MCP_ACTIONS_FILE` | `runtime/data/mcp-actions.json` | Idempotenssin tilat ja tallennetut tulokset |
| `THE_BOT_WEB_MCP_TOKEN_TTL_DAYS` | `30` | Uusien tokenien voimassaoloaika päivissä |
| `THE_BOT_WEB_MCP_ALLOWED_ORIGINS` | tyhjä | Sallitut Origin-arvot pilkuilla erotettuna |
| `THE_BOT_WEB_MCP_ALLOWED_HOSTS` | tyhjä | Sallitut Host-arvot pilkuilla erotettuna |

Docker Compose käyttää token- ja audit-tiedostoille `/runtime/data`-polkua. Koko
`/runtime`-hakemisto on jo liitetty bot-web-säiliöön.

Oletuksena palvelin hyväksyy paikalliset Host- ja same-origin-pyynnöt sekä
`THE_BOT_WEB_PUBLIC_BASE_URL`-osoitteen. Etäagentille määritä sen käyttämä Host-nimi
`THE_BOT_WEB_MCP_ALLOWED_HOSTS`-muuttujassa. Selaimessa käytettävälle MCP-asiakkaalle
määritä myös täsmälliset Origin-arvot `THE_BOT_WEB_MCP_ALLOWED_ORIGINS`-muuttujassa.
Oletusarvoinen same-origin-tarkistus vertailee isäntänimen lisäksi tehokkaan portin.
Oletusportit `80` ja `443` normalisoidaan.

Esimerkki Compose-ympäristöstä:

```yaml
environment:
  - THE_BOT_WEB_MCP_ALLOWED_HOSTS=bot.example.test
  - THE_BOT_WEB_MCP_ALLOWED_ORIGINS=https://bot.example.test
  - THE_BOT_WEB_MCP_ACTIONS_FILE=/runtime/data/mcp-actions.json
  - THE_BOT_WEB_MCP_TOKEN_TTL_DAYS=30
```

## MCP-asiakkaan yhteys

Palvelimen URL on `/mcp`. Jokaisessa pyynnössä tarvitaan bearer-token ja MCP:n
vaatimat Accept-otsakkeet:

```http
POST /mcp
Authorization: Bearer <rawToken>
Content-Type: application/json
Accept: application/json, text/event-stream
```

Esimerkki `tools/list`-pyynnöstä:

```json
{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}
```

Esimerkki top-laskurin hakemisesta:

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

`topCounts.list` palauttaa kaikki tunnetut live-top-laskurit annetulle verkolle.
`topCounts.get` palauttaa yhden laskurin. Molemmat vaativat `READ`-laajuuden.

## Idempotenssi ja audit

`COMMAND`- ja `ADMIN`-työkalut vaativat `_meta.idempotencyKey`-kentän. Avain on
token- ja työkalukohtainen ja enintään 200 merkkiä pitkä. Samalla avaimella ei voi käyttää eri argumentteja.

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

Onnistunut suoritus tallennetaan `THE_BOT_WEB_MCP_ACTIONS_FILE`-tiedostoon.
Uusintapyyntö palauttaa tallennetun vastauksen eikä suorita toimintoa uudelleen.
Kesken oleva suoritus estää uusinnan, jotta mahdollinen sivuvaikutus ei toistu.
Audit-kirjauksen epäonnistuminen ei tee onnistuneesta lähetyksestä uudelleen yritettävää virhettä.
Tallennetuista vastauksista poistetaan salaisuuskentät ja ei-admin-vastauksista käyttäjän
sähköpostiosoitteet sekä liitetyt identiteetit.

## Työkalujen kattavuus

Palvelin tarjoaa 41 työkalua:

- AI ja data: `weather.current`, `weather.compare`, `users.search`, `users.get`,
  `dataValues.query`, `dataValues.aggregate`, `dataValues.stats`, `logs.read`,
  `logs.search`, `image.analyze`.
- Tila ja yhteydet: `bot.status`, `bot.commands.list`, `bot.connections.list`,
  `bot.connections.activity`.
- Live-top-laskurit: `topCounts.list`, `topCounts.get`.
- Komennot ja kanavat: `bot.command.execute`, `bot.message.send`,
  `bot.channel.topic.set`, `bot.channel.mode.set`, `bot.channel.settings.update`.
- Käyttäjät: `bot.users.create`, `bot.users.update`, `bot.users.delete`.
- Konfiguraatio: `bot.config.get`, `bot.config.update`, `bot.config.apply`.
- Hermes: `bot.hermes.get`, `bot.hermes.update`, `bot.hermes.fallback.update`,
  `bot.hermes.backends.update`.
- Media: `bot.media.get`, `bot.media.update`, `bot.media.text.create`.
- Dynaamiset AI-komennot: `bot.aiCommands.get`, `bot.aiCommands.update`,
  `bot.aiCommands.reload`.
- Ilmoitukset: `bot.notifications.list`, `bot.notifications.create`,
  `bot.notifications.update`, `bot.notifications.delete`.

Suorat MCP-komennot eivät käynnistä dynaamisia AI-komentoja. Näin vältetään
agentin oman AI-kutsun rekursiivinen suoritus. Komennot säilyttävät bot-enginessä
tehtävät oikeustarkistukset.

## Turvallisuus

- `/mcp` vaatii bearer-tokenin eikä salli anonyymejä MCP-kutsuja.
- Raw tokenia ei tallenneta token-tiedostoon tai audit-lokiin.
- Host- ja Origin-tarkistukset estävät DNS-rebinding-tyyppiset pyynnöt.
- Sisäiset engine-kutsut vaativat olemassa olevan `THE_BOT_INTERNAL_API_TOKEN` -arvon.
- Tokenin laajuudet tarkistetaan sekä bot-webissä että bot-enginessä.
- Käyttäjähallinnan MCP-vastaukset käyttävät samaa turvallista DTO-projektiota kuin
  web-admin, eivät sisäistä salasana- tai tiivistekenttää.
- Audit-loki sisältää tokenin tunnisteen, työkalun nimen ja lopputuloksen.
- Idempotenssitilat säilytetään atomisesti ja tiedosto on owner-only-tiedosto POSIX-järjestelmissä.

Etäkäytössä käytä HTTPS-yhteyttä ja rajoita pääsy tokenin haltijoille. Älä julkaise
MCP-palvelinta ilman autentikointia.

## Testit

Koko Maven-reaktorin testit:

```sh
mvn -B test
```

Kohdennetut MCP-testit:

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

Frontend-testit ja build:

```sh
cd the_bot_web/frontend
npm test
npm run build
```

Testit kattavat tokenien tallennuksen ja kilpailevan revokauksen, laajuudet,
julkisten ja yksityisten lokien oikeudet, käyttäjäprojektion, kuvien koko- ja
mitatarkistukset, Host- ja Origin-portit, idempotenssin sekä audit-virheet.

## Tekstitiedoston luonti

`bot.media.text.create` vaatii `COMMAND`- tai `ADMIN`-laajuuden. Se tallentaa
tekstin UTF-8-muodossa ja palauttaa julkisen linkin. Linkki näyttää tekstin
selaimessa myös silloin, kun sisältö sisältää HTML-merkintöjä.

```json
{
  "filename": "notes.txt",
  "text": "Muistiinpanot\nToinen rivi",
  "announceToChannel": "IRC-HOKANTHEBOT",
  "caption": "Uudet muistiinpanot"
}
```

`filename` ja `text` ovat pakollisia. Tiedostonimen on päätyttävä `.txt`-päätteeseen.
Tekstin välilyönnit ja rivinvaihdot säilyvät. Työkalu käyttää mediavaraston
nykyistä kokorajaa ja säilytysaikaa. Kuvatekstin raja on 1 000 merkkiä.
Kanava annetaan konfiguroituna aliaksena. `announceToChannel` ja `caption`
voi jättää pois, jolloin työkalu palauttaa vain tallennetun tiedoston linkin.

Vastaus sisältää `url`, `expiresAt`, `announcement` ja `announceToChannel`.
Ilmoituksen tila on `not_requested`, `sent` tai `failed`. `sent` tarkoittaa,
että botin lähetysrajapinta hyväksyi ilmoituksen. Jos ilmoitus epäonnistuu,
tiedosto ja linkki säilyvät. Lähetä palautettu linkki uudelleen työkalulla
`bot.message.send`. Uusi `bot.media.text.create`-kutsu luo uuden tiedoston.
