# Kindle Daily Brief

Every morning this service reads news and opinion feeds, has Claude write a short brief in English,
and emails it to your Kindle as an EPUB. Each story gets a couple of lines on what happened and a
couple on what commentators say. The last chapter teaches English words with a Chinese translation,
an example sentence and when to use them.

## Set up

You need Docker, an API key from <https://platform.claude.com>, and an email account that can send
over SMTP.

1. **Let your Kindle accept the emails.** On Amazon, open *Manage Your Content and Devices >
   Preferences > Personal Document Settings*. Note the `@kindle.com` address of your device, and add
   the address you will send from to the *Approved Personal Document E-mail List*. Amazon does not
   deliver documents from other senders.
2. **Get a mail password.** For Gmail, turn on 2-step verification and create an
   [app password](https://myaccount.google.com/apppasswords).
3. **Fill in the config.** Copy `config/application.example.yml` to `config/application.yml` and set
   the API key, the sender, the recipients and the mail login. Git ignores this file.
4. **Start it.**

   ```
   docker compose up -d --build
   ```

If today's scheduled time has already passed, the first brief is written and sent right away.
After a config change, run `docker compose restart app`.

## How it runs

- Default time: 07:00 New York (`brief.schedule`). If the computer was off, the brief goes out when
  the service is next up that day. On Windows, let Docker Desktop start when you sign in.
- A failed run is tried again after 15 minutes, up to 3 times a day. A retry reuses the saved brief
  and emails only the recipients that have not received it.
- Commentary is based on the headlines and excerpts in the opinion feeds, not on full articles. A
  story that no feed comments on has no commentary line.
- `SENT` in the `delivery` table means that your mail server accepted the email. Amazon reports a
  rejected document by email to the sender.

All settings and their defaults are in
[`src/main/resources/application.yml`](src/main/resources/application.yml).

## API

It has no login, so it listens on this machine only. Do not expose it as it is.

| Request | What it does |
|---|---|
| `POST /api/briefs` | Runs the daily job now. Sends today's brief to anyone who has not received it |
| `POST /api/briefs?newVersion=true` | Writes a new version for today and sends it to everyone |
| `GET /api/briefs` | The 30 latest briefs |
| `GET /api/briefs/{date}/{version}` | One brief as JSON |
| `GET /api/briefs/{date}/{version}/epub` | One brief as an EPUB |

In PowerShell: `Invoke-RestMethod -Method Post http://localhost:8080/api/briefs`

## Database

PostgreSQL is on `localhost:5434` (user, password and database: `brief`). `daily_brief` has the key
`(brief_date, version, id)`, where `id` is a UUID. `delivery` has one row per brief and recipient.

## Develop

Needs JDK 21, with `JAVA_HOME` pointing to it, and a running Docker for the tests.

```
./mvnw test
```

To use another LLM provider, implement `BriefWriter` in place of `ClaudeBriefWriter`.
