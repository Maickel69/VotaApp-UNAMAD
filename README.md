<div align="center">

<img src="Documentacion/banner_github.svg" alt="VotaApp UNAMAD — Encuestas y votaciones estudiantiles con voto secreto" width="100%" />

<br/><br/>

[![Descargar APK](https://img.shields.io/badge/Descargar_APK-v2.5-0B6E4F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk)
[![CI](https://img.shields.io/github/actions/workflow/status/Maickel69/VotaApp-UNAMAD/android-release.yml?branch=main&style=for-the-badge&label=CI&logo=githubactions&logoColor=white)](https://github.com/Maickel69/VotaApp-UNAMAD/actions/workflows/android-release.yml)

![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-7.0_a_16_(API_24--36)-3DDC84?style=flat-square&logo=android&logoColor=white)
![Firebase](https://img.shields.io/badge/Firebase-Auth_+_Firestore-FFCA28?style=flat-square&logo=firebase&logoColor=black)
![Material 3](https://img.shields.io/badge/UI-Material_3-0B6E4F?style=flat-square&logo=materialdesign&logoColor=white)
![Tests de reglas](https://img.shields.io/badge/reglas_Firestore-65_tests-0F5E78?style=flat-square&logo=firebase&logoColor=white)

**App Android para crear encuestas y votaciones en la Universidad Nacional Amazónica de Madre de Dios,<br/>con voto secreto real y reglas que se cumplen en el servidor, no solo en la app.**

[Descargar](#-descargar) · [Capturas](#-capturas) · [Funciones](#-funciones) · [Voto secreto](#-cómo-funciona-el-voto-secreto) · [Arquitectura](#-arquitectura) · [Desarrollo](#-desarrollo)

</div>

---

## 📲 Descargar

1. Descarga **[VotaApp-UNAMAD.apk](https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk)** desde el móvil.
2. Ábrelo y permite instalar apps de esta fuente cuando Android lo pida.
3. Entra con tu correo o con Google y verifica tu código con la Intranet UNAMAD.

> [!TIP]
> Solo hace falta instalarla una vez. La app busca versiones nuevas, las descarga en segundo plano y te avisa con una notificación cuando están listas para instalarse.

---

## 📸 Capturas

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/acceso_claro.png" alt="Pantalla de acceso en modo claro" width="230"/></td>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/acceso_oscuro.png" alt="Pantalla de acceso en modo oscuro" width="230"/></td>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/panel_admin_claro.png" alt="Panel de administración en modo claro" width="230"/></td>
  </tr>
  <tr>
    <td align="center"><sub><b>Acceso</b> · correo o Google</sub></td>
    <td align="center"><sub><b>Acceso</b> · modo oscuro</sub></td>
    <td align="center"><sub><b>Panel admin</b> · indicadores y control</sub></td>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/panel_admin_oscuro.png" alt="Panel de administración en modo oscuro" width="230"/></td>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/editar_encuesta.png" alt="Edición de una encuesta" width="230"/></td>
    <td align="center" width="33%"><img src="Documentacion/capturas/v2/auditoria_resultados.png" alt="Auditoría con resultados por pregunta" width="230"/></td>
  </tr>
  <tr>
    <td align="center"><sub><b>Panel admin</b> · modo oscuro</sub></td>
    <td align="center"><sub><b>Edición</b> · carrera, padrón y fechas</sub></td>
    <td align="center"><sub><b>Auditoría</b> · resultados por pregunta</sub></td>
  </tr>
</table>
</div>

---

## ✨ Funciones

### 🎓 Para estudiantes
- **Acceso** con correo y contraseña o con **Google**, y recuperación de contraseña.
- **Verificación con la Intranet UNAMAD:** el código universitario y la carrera se obtienen de la Intranet, no se escriben a mano. Cada código pertenece a una sola cuenta.
- **Crear encuestas** con preguntas de opción única o múltiple, en 6 categorías.
- **Restringir quién vota:** por carrera (12 escuelas de la UNAMAD), por padrón de códigos (pegados, importados desde `.txt` o `.csv`, o por prefijo de promoción) y por fechas de apertura y cierre.
- **Votar** en un cuestionario guiado, una sola vez por encuesta.
- **Ver resultados** con gráficos de dona y barras, y la opción ganadora.
- **Exportar el acta** en **PDF**, en **CSV** (abre directo en Excel) o como texto para compartir.

### 🛡️ Para administradores
- **Panel** con indicadores, búsqueda y filtros de todas las encuestas.
- **Auditoría:** quién votó (nunca qué votó) y el conteo por alternativa.
- **Gestión** de encuestas y estudiantes, reinicio de conteos.
- **Interruptor "Solo administradores crean encuestas"**, aplicado también en el servidor.

### ⚙️ Para todos
- **Modo claro y oscuro** con el diseño *Swiss Civic*: papel cívico, esmeralda amazónico y tipografía Noto Serif.
- **Aviso sin conexión** y datos sincronizados en tiempo real con Cloud Firestore.
- **Actualizaciones automáticas** en segundo plano, con actualizaciones obligatorias cuando hacen falta.

---

## 🤫 Cómo funciona el voto secreto

Cada voto se guarda en **dos documentos sin relación entre sí**: uno dice *quién* votó y el otro *qué* se votó. Los tres cambios se escriben en una sola transacción: o se guardan todos o ninguno.

```mermaid
flowchart LR
    E["👤 Estudiante<br/>pulsa «Votar»"] --> T{{"Transacción atómica"}}
    T --> V["votos/{uid}<br/><i>QUIÉN votó</i><br/>uid · nombre"]
    T --> P["papeletas/{n}<br/><i>QUÉ se votó</i><br/>solo respuestas"]
    T --> C["encuestas/{id}<br/>totalVotos = n"]
    P --> R["📊 Resultados<br/>se cuentan las papeletas"]
    V --> A["🛡️ Auditoría<br/>lista de participantes"]
```

- **La papeleta no tiene ningún dato del votante.** Su número es solo el valor del contador, así que nadie puede enlazarla con quien la emitió, **ni los administradores**.
- **Las [reglas de Firestore](firestore.rules) hacen cumplir en el servidor:**
  - un voto por persona;
  - una sola papeleta por voto;
  - las fechas de apertura y cierre;
  - las restricciones por carrera y por código;
  - el bloqueo de las preguntas cuando ya hay votos.
- **Los perfiles son privados:** solo el dueño y los administradores pueden leerlos.

---

## 🏗️ Arquitectura

| Capa | Tecnología |
| :--- | :--- |
| App | Kotlin · Views/XML · Material 3 · ViewModel + StateFlow en las pantallas principales |
| Datos | Firebase Authentication · Cloud Firestore (plan gratuito, sin servidor propio) |
| Seguridad | `firestore.rules` con 65 tests en el emulador de Firestore |
| Entrega | GitHub Actions → APK en Releases → actualización automática dentro de la app |

```text
VotaApp-UNAMAD/
├── app/src/main/java/com/example/proyectofinal/
│   ├── LoginActivity.kt              # Acceso con correo o Google
│   ├── VerificarIntranetActivity.kt  # Verificación del código con la Intranet UNAMAD
│   ├── MainActivity.kt               # Panel del estudiante (+ MainViewModel)
│   ├── CrearEncuestaActivity.kt      # Crear y editar encuestas y restricciones
│   ├── RegistrarVotoActivity.kt      # Cuestionario de votación
│   ├── ResultadosActivity.kt         # Resultados y exportación del acta
│   ├── Admin*Activity.kt             # Panel, auditoría y edición para administradores
│   ├── FirebaseRepository.kt         # Datos del estudiante (voto en transacción)
│   ├── AdminRepository.kt            # Datos del administrador
│   ├── ActaExportHelper.kt           # Acta en PDF y CSV
│   └── AppUpdateChecker.kt           # Actualizaciones OTA en segundo plano
├── firestore.rules                   # Reglas de seguridad (esquema documentado)
├── firebase-tests/                   # Tests de las reglas en el emulador
├── releases/version.json             # Versión publicada, leída por la app
└── .github/workflows/                # CI: tests, APK y publicación
```

---

## 🛠️ Desarrollo

**Requisitos:** Android Studio (JDK incluido) y Node.js para los tests de reglas.

```powershell
# Tests unitarios y APK de depuración
.\gradlew.bat testDebugUnitTest assembleDebug

# Tests de las reglas de Firestore (emulador)
cd firebase-tests; npm install; npm test
```

**Publicar una versión:** sube `versionCode` y `versionName` en `app/build.gradle.kts` **y** en `releases/version.json`, y haz merge a `main`. El CI ejecuta los tests, compila el APK y lo publica en la release [`latest-apk`](https://github.com/Maickel69/VotaApp-UNAMAD/releases/tag/latest-apk). Las apps instaladas lo detectan solas.

---

## 🎓 Créditos

<table>
  <tr>
    <td><img src="Documentacion/logo_votaapp_crest.png" alt="Escudo de VotaApp UNAMAD" width="96"/></td>
    <td>
      <b>Universidad Nacional Amazónica de Madre de Dios (UNAMAD)</b><br/>
      Facultad de Ingeniería · Escuela Profesional de Ingeniería de Sistemas e Informática<br/>
      <b>Docente:</b> Ing. Laura Salvatierra, Leonel Christofher<br/>
      <b>Autores:</b> Amezquita Camargo, Maicol Alberto · Torres Saire, Bickmer Fabricio
    </td>
  </tr>
</table>

<sub>La tipografía Noto Serif se distribuye bajo la licencia SIL Open Font License (ver <a href="licenses/NotoSerif-OFL.txt">licenses/</a>).</sub>
