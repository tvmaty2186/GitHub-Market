---
name: "android-apk-sin-publicidad"
description: "Crear, publicar y mantener apps Android propias (APK por GitHub Actions, sin Android Studio): base del proyecto, diseño de pantallas, motor SmartTube para YouTube sin anuncios, ver en la tele, actualizaciones y reportes. Usar al empezar o cambiar cualquier app de Matías, aplicando lo aprendido en FreePlay / Juegos sin publicidad."
---

# Apps Android de Matías: cómo se crean y qué aprendimos

Referencia viva: repo `tvmaty2186/GitHub-Market`.
- `FreePlay-Movil/` = app del celular (FreePlay: juegos, YouTube y Música sin publicidad, ver en la tele).
- `SmartTube/` = app de la tele (SmartTube de yuliskov con nombre/logo propios).
Ante la duda, copiar de ahí.

**Las 3 reglas que más pesan:**
1. **La base primero**: carpetas separadas, publicación automática, actualizador y reporte de errores ANTES de la primera función.
2. **Diseño fijo y único**: lo importante quieto, un solo estilo, un ícono claro por función. Decidido antes de programar.
3. **Nunca dejar al usuario sin respuesta**: siempre "cargando", "no hay nada" o "falló + Reintentar". "No hace nada" es la peor falla.

## Forma de trabajar con Matías
- Responder SIEMPRE en español rioplatense (voseo), corto, con links clickeables. Nunca en inglés.
- Si hace una PREGUNTA: responder y proponer, no construir. Construir con "sí / dale / hacelo". Si dice "tomá las decisiones vos", decidir y avisar qué se decidió.
- Trabaja directo sobre la versión oficial: cada cambio se publica para todos. Por eso: si no compila no se publica, y se avisa qué probar.
- Nunca decir "funciona" sin que se haya probado en el equipo real. Decir "compiló, falta probarlo en el celular".
- Privacidad: decir el riesgo una vez, corto, y que decida Matías.
- Ritmo: lo urgente lo traen los usuarios (se atiende en el momento); la rutina, una vez por semana. No proponer vigilancias cada pocas horas.
- Ahorrar tokens: leer solo la parte del archivo que hace falta (grep/sed).

## 1. La base (hacerla el día uno)
- **Una carpeta y un proyecto Gradle por app** (celular y tele separados: propia versión, propio APK, propio workflow). Nada compartido que al tocarlo rompa a la otra.
- **Una sola rama principal** (la default). Rama de trabajo = igual a la principal; publicar con push fast-forward. Nada de ramas sueltas.
- **Workflow por app** con `paths:` de su carpeta, así un cambio en una no recompila la otra. `[skip ci]` en commits que no deben compilar.
- **versionCode que siempre sube**: minutos desde 2026 (`$(( ($(date +%s) - 1767225600) / 60 ))`) en el celular; 1000 + run_number en la tele.
- **Release fijo** (`apk-juegos`) con el APK y `version.txt` (subir primero el APK y al final la versión) = link estable de descarga.
- **Actualizador dentro de la app** que compara `version.txt` y verifica la versión del APK bajado (GitHub puede entregar el viejo un rato).
- **Firma**: keystore commiteado (`juegos.jks`) para que cada versión instale encima.
- **Reporte de errores con QR / compartir archivo** desde el primer día: registro propio en memoria con hora + datos del equipo y del motor.
- **Gradle sin sorpresas**: reintentar si Maven Central da 429 (`|| (sleep 90 && ./gradlew ...)`); con AGP 7.4 + librerías nuevas agregar `com.android.tools:r8:8.2.47` al classpath (si no, D8 falla al dexar).
- Polling del CI con `gh api` REST (GraphQL bloqueado); si falla, buscar ` e: ` en los logs del job.
- Sin Android Studio: Kotlin con vistas creadas por código; recursos mínimos (íconos vectoriales, estilos).

## 2. Elegir de qué depende la app
- **Apoyarse en algo que ya anda y mantiene otro** en vez de pelear con un motor propio. Ejemplo: YouTube con el motor de SmartTube (MediaServiceCore + ExoPlayer) en vez de GeckoView+uBlock.
- **Copiarlo intacto** (sin modificar por dentro) y poner lo nuestro en una capa aparte (`Yt.kt`, `Engine.kt`). Así se pueden traer los parches solos.
- **Anotar la versión de afuera que usamos** (`motor-upstream.txt`).
- **Revisión semanal automática** (`.github/workflows/motor-semanal.yml`, lunes): si hay parche nuevo lo trae a las dos apps, compila, publica y avisa con un issue "✅ Motor actualizado"; si falla no publica nada y abre "⚠️ Hay un parche que no se pudo aplicar solo".
- Con SmartTube no aparecen anuncios: cuando YouTube cambia algo, el síntoma típico es que los videos no cargan o la búsqueda vuelve vacía.

## 3. Diseño de pantallas (decidir antes de programar)
- **Lo fijo no se mueve**: buscador fijo arriba, barra de navegación abajo, menú ⋮ arriba a la izquierda. El reproductor se arma DEBAJO del buscador, nunca encima.
- **Un ícono = una función, y ninguno parecido a otro.** Lección: dos "lupas" (buscar y tele) confundieron a un usuario, que reportó "el buscador no anda". La tele lleva ícono de televisor.
- **Copiar lo que la gente ya conoce**: barra de abajo como YouTube (Inicio · Shorts · Historial · Tú) y como YouTube Music (Inicio · Me gusta · Listas · Historial), botón de tele como el de transmitir.
- **Las opciones van donde se usan** (menú ⋮ dentro de YouTube), no escondidas en "Configuración".
- **Un solo estilo en toda la app**: fondo oscuro; menús propios que suben desde abajo (clase `Hoja`: íconos, secciones, interruptores, ✓ en lo elegido, valor a la derecha); color de acento por sección (YouTube turquesa `#2EC4B6`, Música rojo `#FF0033`). Los diálogos de Android, con tema oscuro en `estilos.xml` (`android:alertDialogTheme`). Nada de cartelitos blancos sueltos.
- Botones con íconos vectoriales, sin emojis. Lugar para tocar cómodo (≥ 44 dp).
- Antes de dar algo por roto, preguntar "¿qué tocaste?": muchas fallas reportadas son de diseño, no de código.

## 4. Las tres pantallas de cada cosa
Para cada lista o función, además del caso feliz:
- **Cargando** (texto + ruedita), **Vacío** (qué hacer), **Error** (qué pasó + "Reintentar").
- Si algo llega en partes y tarda, **mostrar lo que llegó** en vez de tirar todo por un timeout (lección del canal de YouTube que "no hacía nada").
- Las acciones del usuario (buscar, abrir canal) **nunca esperan atrás** de cargas de fondo: pool de hilos sin límite fijo (antes 3 hilos y la búsqueda quedaba en cola).
- Plan B cuando YouTube no manda nada: búsqueda sin filtro, canal por nombre, inicio armado con búsquedas.
- Pedir cada cosa UNA vez (una vez cargó, guardar el estado; nunca volver a pedir en cada redibujado: eso hizo un bucle infinito).

## 5. Textos
- Pasos numerados y concretos ("1. Tocá… 2. Pegá… 3. Volvé a FreePlay").
- Anticipar los mensajes raros de afuera: "Si la página dice *already redeemed*, no pasa nada: ya quedó conectado".
- Nada de palabras técnicas; en castellano con voseo; decir dónde exactamente está cada cosa ("Configuración → Control remoto → Añadir dispositivo").

## 6. Probar y publicar
- Cambios chicos y seguidos, cada versión con algo claro para probar.
- Al publicar, avisar: número de versión, qué cambió, qué probar y qué no se pudo probar desde acá.
- Si no compila no se publica nada (los usuarios no reciben nada roto). Leer el error, corregir y volver a publicar.

## Técnico: lo que ya sabemos que funciona

### YouTube con el motor de SmartTube (celular)
- Módulos: `youtubeapi`, `mediaserviceinterfaces`, `sharedutils`, `commons-io`, exoplayer (`library-core`, `dash`, `hls`, `sabr`, `ui`), `j2v8` vacío. `missingDimensionStrategy 'default','stfdroid'`.
- Sin sesión, el inicio y tendencias vienen vacíos: armar secciones con búsquedas y "Porque viste…".
- Los Observables de canal/inicio emiten en muchas partes (continuaciones): juntar con límite de tiempo y quedarse con lo que llegó.
- Iniciar sesión: `signInService.signInObserve()` da un código para youtube.com/activate; la espera tiene que vivir fuera de la pantalla (Android puede cerrarla mientras la persona está en el navegador).
- Extras que ya andan: calidad, velocidad, subtítulos, SponsorBlock, seguir donde quedó, DeArrow, capítulos, comentarios, canal, suscripciones, listas, historial, Shorts.

### Ver en la tele desde el celular
- Protocolo "lounge" de YouTube (el mismo de "Vincular con código de TV"): `pairing/get_screen` con el código de 12 números → `get_lounge_token_batch` → `bc/bind` como REMOTE_CONTROL → comandos `setPlaylist`, `play`, `pause`, `seekTo`, `next`, `previous`, `setVolume`, `stopVideo`; escuchar `nowPlaying` / `onStateChange` con long-poll.
- Funciona con SmartTube en la tele y con la app de YouTube de cualquier Smart TV. Se vincula una vez; se guarda la tele.
- UI compartida (`TeleUi`) para YouTube y Música: botón, franja "En la tele…" y control remoto.

### Android Auto
- `MediaBrowserServiceCompat` + árbol + búsqueda + carátulas. IMPRESCINDIBLE pedir **foco de audio** al empezar a sonar. Al conectar, `setActive(true)` aunque no haya pantalla.

### Juegos sin publicidad
- `VpnService` que solo enruta un DNS falso para las apps elegidas (`addAllowedApplication`), reenviando a AdGuard Family + listas. Avisar de "DNS privado" en Automático.
- No construir trucos de monedas ni clientes modificados de juegos.

### Lo que ya NO usamos (y por qué)
- GeckoView + uBlock para YouTube: pausas solas en ventana chica, sesiones que se pisan, TV en cuadros blancos y negros, mucho mantenimiento. Reemplazado por el motor de SmartTube.
- App de TV propia: reemplazada por SmartTube con nuestro nombre, logo, actualizador y reporte por QR.
