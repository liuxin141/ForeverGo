# CN login probe

A tiny standalone demo that tests the **China Battle.net login handshake** without building the
Android app or running Wine. It replays the BGS web-auth handshake from
`app/src/main/java/app/gamenative/ui/screen/wow/auth/BgsClient.kt`.

## What it checks

1. TLS connection to `<host>:1119` (CN: `cn.actual.battlenet.com.cn`)
2. `ConnectionService.Connect` -> client id
3. `AuthenticationService.Logon` (web) -> `web_auth_url` notification
4. Optionally `GET` the returned sign-in URL to see if the page answers

## Run with Docker

```bash
docker build -t forevergo-cn-login-demo tools/cn-login-demo
docker run --rm forevergo-cn-login-demo
# only CN, with the sign-in page check:
docker run --rm forevergo-cn-login-demo --check-url cn.actual.battlenet.com.cn
```

## Run with plain Python 3 (no dependencies)

```bash
python tools/cn-login-demo/probe.py --check-url
```

## Expected result (2026-12-28)

```
=== cn.actual.battlenet.com.cn (build=71619, locale=zhCN, platform=WinA) ===
  TLS ok, cipher=TLS_AES_256_GCM_SHA384
  connect() clientId bytes: 33
  web_auth_url: https://account.battlenet.com.cn/login/?externalChallenge=login&app=wow
```

The US control host returns `https://us.account.battle.net/login/?externalChallenge=login&app=wow`.
No account, password or ticket is used and nothing is stored.
