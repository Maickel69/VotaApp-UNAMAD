# VotaApp UNAMAD

App Android de encuestas y votaciones estudiantiles de la UNAMAD. Kotlin con Views/XML (no Compose), Material 3, Firebase Auth + Firestore. Un solo módulo `:app`, paquete `com.example.proyectofinal`. Código, nombres y UI en español.

## Comandos
`JAVA_HOME` no está definido en esta máquina y el `java` del PATH es el 23: usa el JDK de Android Studio.
```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat testDebugUnitTest --console=plain   # tests unitarios (~1 min)
.\gradlew.bat assembleDebug --console=plain       # APK debug
.\gradlew.bat :app:compileDebugKotlin             # solo comprobar que compila
```
Reglas de Firestore (emulador, Node): `cd firebase-tests; npm test`.

## Arquitectura
- Una Activity por pantalla (ver `AndroidManifest.xml`; entrada en `LoginActivity`). Rol estudiante: `MainActivity`, `RegistrarVotoActivity`, `ResultadosActivity`, `CrearEncuestaActivity`, `GestionarPreguntasActivity`. Rol admin: `Admin*Activity`.
- Estado: `MainViewModel` y `AdminDashboardViewModel` exponen un estado inmutable y la Activity solo lo pinta. Las demás pantallas aún llevan la lógica en la Activity.
- Datos: `FirebaseRepository` (estudiante) y `AdminRepository` (admin) son `object` singletons. El mapeo Firestore → modelo está en `FirestoreMappers.kt` (no dupliques parsers). Los modelos están en `Models.kt` / `AdminModels.kt`, y el catálogo de carreras en `CatalogoUnamad`.
- Firestore: `users/{uid}` (privado: solo el dueño y los admins), `admins/{uid}` (si existe el doc, el usuario es admin), `codigos_registrados` (reserva de cada código: se escribe junto con el perfil, y el código de un perfil siempre debe estar reservado a su nombre; los admins lo liberan o reasignan desde `AdminRepository`), `reportes_suplantacion` (un estudiante reclama un código que tiene otra cuenta; el admin lo transfiere o lo descarta), `config/app` (`soloAdminsCreanEncuestas`: si es `true`, las reglas solo dejan crear encuestas a los admins), `encuestas/{id}` con `preguntas` embebidas. Los lotes tienen un máximo de 450 operaciones (`MAX_BATCH_OPS`).
- Voto secreto: `votos/{uid}` guarda solo QUIÉN votó y `papeletas/{n}` solo QUÉ se votó. Un voto es una transacción que escribe `votos/{uid}`, `papeletas/{n}` y `totalVotos = n` en la encuesta. Nadie, ni los admins, puede enlazar una papeleta con su votante: no añadas campos que lo permitan. Para reiniciar: primero `totalVotos = 0` y `activa = false`; después se borran votos y papeletas. Con `totalVotos > 0` las preguntas no se pueden editar.
- `firestore.rules` documenta el esquema y valida los campos: si cambias un campo en Kotlin, actualiza las reglas y `firebase-tests/`. Proyecto Firebase: `votaapp-unamad-2026`.
- `VerificarIntranetActivity`: verifica la Intranet UNAMAD de forma nativa, sin WebView visible.

## Releases y OTA
- CI (`.github/workflows/android-release.yml`): en cada push a `main` corre los tests, compila el APK y lo publica en la release `latest-apk`.
- `AppUpdateChecker` lee `releases/version.json` de GitHub. Al publicar versión, sube `versionCode`/`versionName` en `app/build.gradle.kts` **y** en `releases/version.json` con los mismos valores.

## Diseño y documentación
- Tema "Swiss Civic": Light Paper Ballot (claro) y Dark Canopy (oscuro) en `res/values*/themes.xml` y `colors.xml`. Reutiliza los tokens de color existentes; no pongas colores hardcodeados.
- Edge-to-edge e IME: usa `UiInsetsHelper`.
- Logo maestro: `Documentacion/VectorCraft/VotaApp_UNAMAD_Master_Logo.vectorcraft`. Para editarlo, y para los informes `.docx` de `Documentacion/`, usa el MCP `artcraft` (VectorCraft y WordCraft).
- `Documentacion/*.py` regeneran informes, diagramas y presentaciones. No los toques salvo que te lo pidan.
