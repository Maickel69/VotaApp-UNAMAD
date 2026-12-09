import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import { deleteField, doc, getDoc, setDoc, Timestamp, updateDoc } from 'firebase/firestore';

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: 'demo-votaapp',
    firestore: {
      rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8'),
    },
  });
});

after(async () => {
  await testEnv?.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

function dbFor(uid) {
  return testEnv.authenticatedContext(uid).firestore();
}

function seedSinReglas(fn) {
  return testEnv.withSecurityRulesDisabled(async (ctx) => fn(ctx.firestore()));
}

describe('codigos_registrados', () => {
  it('un estudiante puede reservar su propio código', async () => {
    const db = dbFor('uid-a');
    await assertSucceeds(
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
  });

  it('no puede reservar un código a nombre de otro', async () => {
    const db = dbFor('uid-a');
    await assertFails(
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-b', fechaRegistro: 1 }),
    );
  });

  it('no puede leer el código reservado por otro estudiante', async () => {
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-b', fechaRegistro: 1 }),
    );
    await assertFails(getDoc(doc(dbFor('uid-a'), 'codigos_registrados', '202201')));
  });

  it('sí puede leer su propio código', async () => {
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
    await assertSucceeds(getDoc(doc(dbFor('uid-a'), 'codigos_registrados', '202201')));
  });

  it('puede comprobar que un código libre no existe', async () => {
    const snap = await assertSucceeds(
      getDoc(doc(dbFor('uid-a'), 'codigos_registrados', '999999')),
    );
    assert.equal(snap.exists(), false);
  });

  it('un usuario anónimo no puede reservar un código', async () => {
    const db = testEnv.unauthenticatedContext().firestore();
    await assertFails(
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
  });
});

function votoValido(uid) {
  return {
    uid,
    participante: 'Estudiante - 202201',
    fechaVoto: '2026-01-01 10:00',
    respuestas: {},
  };
}

async function seedEncuesta(id, extra = {}) {
  await seedSinReglas((db) =>
    setDoc(doc(db, 'encuestas', id), {
      titulo: 'Encuesta de prueba',
      descripcion: 'x',
      categoria: 'General',
      activa: true,
      fechaCreacion: '2026-01-01 10:00',
      creadorUid: 'uid-admin',
      creadorNombre: 'Admin',
      preguntas: [],
      ...extra,
    }),
  );
}

describe('ventana de votación', () => {
  it('bloquea el voto antes de la apertura', async () => {
    await seedEncuesta('enc-futura', {
      fechaInicio: Timestamp.fromMillis(Date.now() + 3_600_000),
    });
    await assertFails(
      setDoc(
        doc(dbFor('uid-b'), 'encuestas', 'enc-futura', 'votos', 'uid-b'),
        votoValido('uid-b'),
      ),
    );
  });

  it('bloquea el voto después del cierre', async () => {
    await seedEncuesta('enc-cerrada', {
      fechaCierre: Timestamp.fromMillis(Date.now() - 3_600_000),
    });
    await assertFails(
      setDoc(
        doc(dbFor('uid-b'), 'encuestas', 'enc-cerrada', 'votos', 'uid-b'),
        votoValido('uid-b'),
      ),
    );
  });

  it('permite votar dentro de la ventana', async () => {
    await seedEncuesta('enc-abierta', {
      fechaInicio: Timestamp.fromMillis(Date.now() - 3_600_000),
      fechaCierre: Timestamp.fromMillis(Date.now() + 3_600_000),
    });
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-b'), 'encuestas', 'enc-abierta', 'votos', 'uid-b'),
        votoValido('uid-b'),
      ),
    );
  });

  it('sin fechas configuradas no restringe', async () => {
    await seedEncuesta('enc-sin-ventana');
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-b'), 'encuestas', 'enc-sin-ventana', 'votos', 'uid-b'),
        votoValido('uid-b'),
      ),
    );
  });
});

// A diferencia de los tests de arriba, aquí la encuesta se escribe pasando por las
// reglas, igual que AdminRepository.crearEncuesta / actualizarEncuesta.
function encuestaNueva(creadorUid, extra = {}) {
  return {
    titulo: 'Encuesta con ventana',
    descripcion: 'x',
    categoria: 'General',
    activa: true,
    fechaCreacion: '2026-01-01 10:00',
    creadorUid,
    creadorNombre: 'Creador',
    preguntas: [],
    carreraRestringida: 'TODAS',
    codigosPermitidos: '',
    ...extra,
  };
}

describe('escritura de la ventana de votación', () => {
  const ahora = Date.now();
  const inicio = Timestamp.fromMillis(ahora + 3_600_000);
  const cierre = Timestamp.fromMillis(ahora + 7_200_000);

  it('el creador puede crear una encuesta con apertura y cierre', async () => {
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'enc-v1'),
        encuestaNueva('uid-a', { fechaInicio: inicio, fechaCierre: cierre }),
      ),
    );
  });

  it('acepta solo la fecha de cierre', async () => {
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'enc-v2'),
        encuestaNueva('uid-a', { fechaCierre: cierre }),
      ),
    );
  });

  it('rechaza un cierre anterior o igual a la apertura', async () => {
    await assertFails(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'enc-v3'),
        encuestaNueva('uid-a', { fechaInicio: cierre, fechaCierre: inicio }),
      ),
    );
    await assertFails(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'enc-v4'),
        encuestaNueva('uid-a', { fechaInicio: inicio, fechaCierre: inicio }),
      ),
    );
  });

  it('rechaza fechas que no son timestamp', async () => {
    await assertFails(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'enc-v5'),
        encuestaNueva('uid-a', { fechaInicio: '2026-01-01 10:00' }),
      ),
    );
  });

  it('el creador puede añadir y luego quitar la ventana al editar', async () => {
    const db = dbFor('uid-a');
    const ref = doc(db, 'encuestas', 'enc-v6');
    await assertSucceeds(setDoc(ref, encuestaNueva('uid-a')));
    await assertSucceeds(updateDoc(ref, { fechaInicio: inicio, fechaCierre: cierre }));
    await assertSucceeds(updateDoc(ref, { fechaInicio: deleteField(), fechaCierre: deleteField() }));
  });

  it('otro estudiante no puede cambiar la ventana', async () => {
    await assertSucceeds(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'enc-v7'), encuestaNueva('uid-a')),
    );
    await assertFails(
      updateDoc(doc(dbFor('uid-b'), 'encuestas', 'enc-v7'), { fechaCierre: cierre }),
    );
  });
});

// Estas pruebas documentan el objetivo de la migración. Se activarán cuando
// el cliente compatible esté adoptado y se desplieguen las reglas estrictas.
describe.skip('reglas estrictas pendientes de migración', () => {
  it('un estudiante no puede leer users/{otroUid}', async () => {
    await seedSinReglas((db) =>
      setDoc(doc(db, 'users', 'uid-b'), {
        uid: 'uid-b',
        nombre: 'Otro Estudiante',
        codigoUniversitario: '202202',
        email: 'otro@unamad.edu.pe',
        fechaRegistro: 1,
      }),
    );
    await assertFails(getDoc(doc(dbFor('uid-a'), 'users', 'uid-b')));
  });

  it('un estudiante no puede leer los votos de otro', async () => {
    await seedSinReglas((db) =>
      setDoc(doc(db, 'encuestas', 'enc-1', 'votos', 'uid-b'), {
        uid: 'uid-b',
        participante: 'Otro - 202202',
        fechaVoto: '2026-01-01 10:00',
        respuestas: {},
      }),
    );
    await assertFails(getDoc(doc(dbFor('uid-a'), 'encuestas', 'enc-1', 'votos', 'uid-b')));
  });

  it('no se pueden editar las preguntas cuando ya existen votos', async () => {
    await seedSinReglas(async (db) => {
      await setDoc(doc(db, 'encuestas', 'enc-1'), {
        titulo: 'Encuesta con votos',
        descripcion: 'x',
        categoria: 'General',
        activa: true,
        fechaCreacion: '2026-01-01 10:00',
        creadorUid: 'uid-a',
        creadorNombre: 'Creador',
        preguntas: [],
        votosCount: 1,
      });
    });
    const db = dbFor('uid-a');
    const snap = await getDoc(doc(db, 'encuestas', 'enc-1'));
    await assertFails(setDoc(doc(db, 'encuestas', 'enc-1'), { ...snap.data(), preguntas: [] }));
  });
});
