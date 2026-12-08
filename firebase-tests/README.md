# Pruebas de reglas de Firestore

Suite con `@firebase/rules-unit-testing` contra el emulador local de Firestore.
No toca la base de datos real.

## Uso

```bash
cd firebase-tests
npm install
npm test
```

`npm test` arranca el emulador de Firestore (usa `../firebase.json` y
`../firestore.rules`), ejecuta las pruebas y lo apaga.

## Qué cubre

- `codigos_registrados`: reservar el código propio, no reservar el de otro,
  no leer códigos ajenos (anti-enumeración), leer el propio y comprobar que un
  código libre no existe.

- Bloque `describe.skip` con las expectativas de las reglas estrictas futuras:
  `users` y `votos` privados, y bloqueo de edición de preguntas cuando ya hay
  votos. Se activarán cuando el cliente compatible esté adoptado y se
  desplieguen las reglas estrictas.

## Requisitos

- Node.js 18+
- Java 17+ (lo exige el emulador de Firestore)
