# Ключи подписи

Локальные релизы подписываются ключом `keys/release.jks` (алиас `silo`, владелец
`CN=Pavel Poliakov`), который хранится только на этой машине и добавлен в `.gitignore`.

`freekeys.jks` (`CN=Yuri Yushkin`, алиас `freekeys`) — ключ автора исходного проекта
`YouROK/TorrServe`. Пароль от него в форке не используется; оставлен как значение
по умолчанию для совместимости с CI.

## Как подписывается

`./build.sh` берёт параметры подписи в таком порядке:

1. `keys/keystore.properties` (если файл есть и в нём заполнен `storePassword`);
2. переменная окружения `KS_PASS` (и `KEY_PASS`, `KEY_ALIAS`);
3. спрашивает в консоли.

Локальный `keys/keystore.properties` (создан вручную, в git не попадает):

```properties
storeFile=keys/release.jks
storePassword=пароль_keystore
keyAlias=silo
keyPassword=пароль_ключа
```

Без `storeFile` используется `keys/freekeys.jks`. Сборка без пароля (только debug):
`./build.sh --debug`.

При переходе на новый ключ старый APK на устройстве (подписанный `CN=Yuri Yushkin`
или debug-ключом) нужно один раз удалить — Android не ставит обновление поверх чужой подписи.

## Имя файла

Release: `app/build/outputs/apk/release/TorrServe_Silo.X.Client.apk`,
debug: `.../debug/TorrServe_Silo.X.Client-debug.apk`, где `X` — `versionName`
из `app/build.gradle` (`versionCode`/`versionName` меняются вручную).

## Сборка релиза APK в GitHub Actions

Тег вида `Silo.N.Client` (например `Silo.1.Client`) — при пуше такого тега
workflow `.github/workflows/release-apk.yml` собирает подписанный APK
(`TorrServe_Silo.1.Client.apk`), считает SHA256 и создаёт релиз с этими файлами.

Номер после `Silo.` становится `versionCode`, тег целиком — `versionName`,
поэтому в `app/build.gradle` версию для релиза руками менять не нужно.

Секреты репозитория (Settings → Secrets and variables → Actions):

Чтобы CI подписывал тем же новым ключом, обновите секреты репозитория
(Settings → Secrets and variables → Actions):

| Секрет | Что положить |
|---|---|
| `KEYSTORE_BASE64` | результат `base64 -w0 keys/release.jks` |
| `KEYSTORE_PASSWORD` | пароль хранилища |
| `KEY_PASSWORD` | пароль ключа (если отличается) |
| `KEY_ALIAS` | `silo` |

Сгенерировать base64 локально:

```bash
base64 -w0 keys/release.jks
```

Проверить локально ту же сборку, что делает CI:

```bash
KS_PASS='пароль' KEY_PASS='пароль' ./build.sh -PversionName=Silo.1.Client -PversionCode=1
```
