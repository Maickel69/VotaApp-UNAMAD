import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collection,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  setDoc,
  serverTimestamp,
  Timestamp,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';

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

// ---------------------------------------------------------------------------
// Datos de apoyo
// ---------------------------------------------------------------------------

const CREADOR = 'uid-creador';

function encuestaBase(extra = {}) {
  return {
    titulo: 'Encuesta de prueba',
    descripcion: 'x',
    categoria: 'General',
    activa: true,
    fechaCreacion: '2026-01-01 10:00',
    creadorUid: CREADOR,
    creadorNombre: 'Creador',
    preguntas: [{ id: 'p1', texto: '¿?', tipo: 'UNICA', alternativas: [] }],
    carreraRestringida: 'TODAS',
    codigosPermitidos: '',
    totalVotos: 0,
    ...extra,
  };
}

async function seedEncuesta(id, extra = {}) {
  await seedSinReglas((db) => setDoc(doc(db, 'encuestas', id), encuestaBase(extra)));
}

async function seedUsuario(uid, extra = {}) {
  await seedSinReglas((db) =>
    setDoc(doc(db, 'users', uid), {
      uid,
      nombre: 'Estudiante',
      codigoUniversitario: '',
      email: `${uid}@unamad.edu.pe`,
      fechaRegistro: 1,
      ...extra,
    }),
  );
}

async function seedAdmin(uid) {
  await seedSinReglas((db) => setDoc(doc(db, 'admins', uid), { activo: true }));
}

/**
 * Un voto como lo escribe la app: votos/{uid} + papeletas/{n} + totalVotos = n,
 * en una sola escritura atómica. `opciones` permite fabricar lotes tramposos.
 */
function votar(uid, encuestaId, totalAntes, opciones = {}) {
  const db = dbFor(uid);
  const n = totalAntes + 1;
  const {
    voto = { uid, participante: 'Estudiante - 202201' },
    papeletas = [{ id: String(n), data: { respuestas: { p1: ['a1'] } } }],
    nuevoTotal = n,
    conVoto = true,
    conContador = true,
  } = opciones;
  const batch = writeBatch(db);
  if (conVoto) batch.set(doc(db, 'encuestas', encuestaId, 'votos', uid), voto);
  for (const p of papeletas) {
    batch.set(doc(db, 'encuestas', encuestaId, 'papeletas', p.id), p.data);
  }
  if (conContador) {
    batch.update(doc(db, 'encuestas', encuestaId), { totalVotos: nuevoTotal });
  }
  return batch.commit();
}

// ---------------------------------------------------------------------------
// codigos_registrados
// ---------------------------------------------------------------------------

function perfilNuevo(uid, codigo) {
  return {
    uid,
    nombre: 'Estudiante',
    codigoUniversitario: codigo,
    email: `${uid}@unamad.edu.pe`,
    fechaRegistro: 1,
  };
}

/** Como lo hace la app: perfil con el código + reserva, en una sola escritura. */
async function reservarCodigo(uid, codigo) {
  await seedUsuario(uid);
  const db = dbFor(uid);
  const batch = writeBatch(db);
  batch.update(doc(db, 'users', uid), { codigoUniversitario: codigo });
  batch.set(doc(db, 'codigos_registrados', codigo), { uid, fechaRegistro: 1 });
  return batch.commit();
}

describe('codigos_registrados', () => {
  it('un estudiante puede reservar su código junto con su perfil', async () => {
    await assertSucceeds(reservarCodigo('uid-a', '202201'));
  });

  it('también al registrarse por primera vez (sin perfil previo)', async () => {
    const db = dbFor('uid-a');
    const batch = writeBatch(db);
    batch.set(doc(db, 'users', 'uid-a'), perfilNuevo('uid-a', '202201'));
    batch.set(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 });
    await assertSucceeds(batch.commit());
  });

  it('no puede reservar un código sin ponerlo en su perfil (acaparar códigos)', async () => {
    await seedUsuario('uid-a');
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
  });

  it('no puede reservar un segundo código si ya tenía uno', async () => {
    await seedUsuario('uid-a', { codigoUniversitario: '202201' });
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
    const db = dbFor('uid-a');
    await assertFails(
      setDoc(doc(db, 'codigos_registrados', '202299'), { uid: 'uid-a', fechaRegistro: 1 }),
    );
  });

  it('no puede poner en su perfil un código que no reservó', async () => {
    await seedUsuario('uid-a');
    await assertFails(updateDoc(doc(dbFor('uid-a'), 'users', 'uid-a'), { codigoUniversitario: '202201' }));
  });

  it('no puede poner en su perfil el código reservado por otro', async () => {
    await seedUsuario('uid-a');
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-b', fechaRegistro: 1 }),
    );
    await assertFails(updateDoc(doc(dbFor('uid-a'), 'users', 'uid-a'), { codigoUniversitario: '202201' }));
  });

  it('un admin puede leer, reasignar y liberar cualquier código', async () => {
    await seedAdmin('uid-admin');
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-b', fechaRegistro: 1 }),
    );
    const db = dbFor('uid-admin');
    await assertSucceeds(getDoc(doc(db, 'codigos_registrados', '202201')));
    await assertSucceeds(
      setDoc(doc(db, 'codigos_registrados', '202201'), { uid: 'uid-a', fechaRegistro: 2 }),
    );
    await assertSucceeds(
      setDoc(doc(db, 'codigos_registrados', '202288'), { uid: 'uid-c', fechaRegistro: 2 }),
    );
    await assertSucceeds(deleteDoc(doc(db, 'codigos_registrados', '202288')));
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

// ---------------------------------------------------------------------------
// users: perfil privado y campos bloqueados
// ---------------------------------------------------------------------------

describe('users', () => {
  it('un estudiante no puede leer users/{otroUid}', async () => {
    await seedUsuario('uid-b', { codigoUniversitario: '202202' });
    await assertFails(getDoc(doc(dbFor('uid-a'), 'users', 'uid-b')));
  });

  it('un estudiante sí puede leer su propio perfil', async () => {
    await seedUsuario('uid-a');
    await assertSucceeds(getDoc(doc(dbFor('uid-a'), 'users', 'uid-a')));
  });

  it('un admin puede leer cualquier perfil', async () => {
    await seedAdmin('uid-admin');
    await seedUsuario('uid-b');
    await assertSucceeds(getDoc(doc(dbFor('uid-admin'), 'users', 'uid-b')));
  });

  it('un estudiante no puede listar todos los usuarios', async () => {
    await seedUsuario('uid-b');
    await assertFails(getDocs(collection(dbFor('uid-a'), 'users')));
  });

  it('puede fijar su carrera si estaba vacía, pero no cambiarla después', async () => {
    await seedUsuario('uid-a', { carrera: '' });
    const ref = doc(dbFor('uid-a'), 'users', 'uid-a');
    await assertSucceeds(updateDoc(ref, { carrera: 'Enfermería' }));
    await assertFails(updateDoc(ref, { carrera: 'Derecho y Ciencias Políticas' }));
  });

  it('un admin sí puede corregir la carrera', async () => {
    await seedAdmin('uid-admin');
    await seedUsuario('uid-a', { carrera: 'Enfermería' });
    await assertSucceeds(
      updateDoc(doc(dbFor('uid-admin'), 'users', 'uid-a'), { carrera: 'Ecoturismo' }),
    );
  });

  it('el código universitario sigue bloqueado una vez fijado', async () => {
    await seedUsuario('uid-a', { codigoUniversitario: '202201' });
    await assertFails(
      updateDoc(doc(dbFor('uid-a'), 'users', 'uid-a'), { codigoUniversitario: '202299' }),
    );
  });
});

// ---------------------------------------------------------------------------
// Escritura de encuestas
// ---------------------------------------------------------------------------

describe('escritura de encuestas', () => {
  const ahora = Date.now();
  const inicio = Timestamp.fromMillis(ahora + 3_600_000);
  const cierre = Timestamp.fromMillis(ahora + 7_200_000);

  function nueva(extra = {}) {
    return encuestaBase({ creadorUid: 'uid-a', ...extra });
  }

  it('el creador puede crear una encuesta con apertura y cierre', async () => {
    await assertSucceeds(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'e1'), nueva({ fechaInicio: inicio, fechaCierre: cierre })),
    );
  });

  it('acepta solo la fecha de cierre', async () => {
    await assertSucceeds(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'e2'), nueva({ fechaCierre: cierre })),
    );
  });

  it('rechaza un cierre anterior o igual a la apertura', async () => {
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'e3'), nueva({ fechaInicio: cierre, fechaCierre: inicio })),
    );
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'e4'), nueva({ fechaInicio: inicio, fechaCierre: inicio })),
    );
  });

  it('rechaza fechas que no son timestamp', async () => {
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'e5'), nueva({ fechaInicio: '2026-01-01 10:00' })),
    );
  });

  it('el creador puede añadir y luego quitar la ventana al editar', async () => {
    const ref = doc(dbFor('uid-a'), 'encuestas', 'e6');
    await assertSucceeds(setDoc(ref, nueva()));
    await assertSucceeds(updateDoc(ref, { fechaInicio: inicio, fechaCierre: cierre }));
    await assertSucceeds(updateDoc(ref, { fechaInicio: deleteField(), fechaCierre: deleteField() }));
  });

  it('otro estudiante no puede cambiar la ventana', async () => {
    await assertSucceeds(setDoc(doc(dbFor('uid-a'), 'encuestas', 'e7'), nueva()));
    await assertFails(updateDoc(doc(dbFor('uid-b'), 'encuestas', 'e7'), { fechaCierre: cierre }));
  });

  it('acepta todas las categorías que ofrece la app', async () => {
    const categorias = ['General', 'Votación', 'Satisfacción', 'Académica', 'Estudiantil', 'Institucional'];
    for (const [i, categoria] of categorias.entries()) {
      await assertSucceeds(
        setDoc(doc(dbFor('uid-a'), 'encuestas', `cat-${i}`), nueva({ categoria })),
      );
    }
  });

  it('acepta la lista de códigos permitidos', async () => {
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-a'), 'encuestas', 'e8'),
        nueva({ codigosPermitidos: '2022, 202301', codigosPermitidosLista: ['2022', '202301'] }),
      ),
    );
  });

  it('no se puede crear una encuesta con votos ya contados', async () => {
    await assertFails(setDoc(doc(dbFor('uid-a'), 'encuestas', 'e9'), nueva({ totalVotos: 5 })));
  });
});

// ---------------------------------------------------------------------------
// Voto atómico: votos + papeleta + contador
// ---------------------------------------------------------------------------

describe('voto atómico', () => {
  beforeEach(async () => {
    await seedEncuesta('enc');
  });

  it('un voto completo se acepta', async () => {
    await assertSucceeds(votar('uid-a', 'enc', 0));
  });

  it('dos estudiantes votan uno tras otro', async () => {
    await assertSucceeds(votar('uid-a', 'enc', 0));
    await assertSucceeds(votar('uid-b', 'enc', 1));
  });

  it('no se puede votar dos veces', async () => {
    await assertSucceeds(votar('uid-a', 'enc', 0));
    await assertFails(votar('uid-a', 'enc', 1));
  });

  it('el voto exige su papeleta', async () => {
    await assertFails(votar('uid-a', 'enc', 0, { papeletas: [] }));
  });

  it('el voto exige subir el contador', async () => {
    await assertFails(votar('uid-a', 'enc', 0, { conContador: false }));
  });

  it('una papeleta sin voto se rechaza', async () => {
    await assertFails(votar('uid-a', 'enc', 0, { conVoto: false }));
  });

  it('no se pueden meter dos papeletas en un voto', async () => {
    await assertFails(
      votar('uid-a', 'enc', 0, {
        papeletas: [
          { id: '1', data: { respuestas: { p1: ['a1'] } } },
          { id: '2', data: { respuestas: { p1: ['a1'] } } },
        ],
      }),
    );
  });

  it('el contador no puede saltar más de uno', async () => {
    await assertFails(
      votar('uid-a', 'enc', 0, {
        nuevoTotal: 2,
        papeletas: [{ id: '2', data: { respuestas: { p1: ['a1'] } } }],
      }),
    );
  });

  it('el número de la papeleta debe ser el del contador', async () => {
    await assertFails(
      votar('uid-a', 'enc', 0, {
        papeletas: [{ id: 'mi-papeleta', data: { respuestas: { p1: ['a1'] } } }],
      }),
    );
  });

  it('la papeleta no puede llevar datos del votante', async () => {
    await assertFails(
      votar('uid-a', 'enc', 0, {
        papeletas: [{ id: '1', data: { respuestas: { p1: ['a1'] }, uid: 'uid-a' } }],
      }),
    );
  });

  it('el registro de voto no puede llevar respuestas', async () => {
    await assertFails(
      votar('uid-a', 'enc', 0, {
        voto: { uid: 'uid-a', participante: 'Estudiante', respuestas: { p1: ['a1'] } },
      }),
    );
  });

  it('no se puede votar a nombre de otro', async () => {
    const db = dbFor('uid-a');
    const batch = writeBatch(db);
    batch.set(doc(db, 'encuestas', 'enc', 'votos', 'uid-b'), { uid: 'uid-b', participante: 'Otro' });
    batch.set(doc(db, 'encuestas', 'enc', 'papeletas', '1'), { respuestas: { p1: ['a1'] } });
    batch.update(doc(db, 'encuestas', 'enc'), { totalVotos: 1 });
    await assertFails(batch.commit());
  });

  it('un estudiante no puede subir el contador sin votar', async () => {
    await assertFails(updateDoc(doc(dbFor('uid-a'), 'encuestas', 'enc'), { totalVotos: 1 }));
  });

  it('no se puede votar en una encuesta inactiva', async () => {
    await seedEncuesta('inactiva', { activa: false });
    await assertFails(votar('uid-a', 'inactiva', 0));
  });
});

// ---------------------------------------------------------------------------
// Ventana de votación
// ---------------------------------------------------------------------------

describe('ventana de votación', () => {
  it('bloquea el voto antes de la apertura', async () => {
    await seedEncuesta('futura', { fechaInicio: Timestamp.fromMillis(Date.now() + 3_600_000) });
    await assertFails(votar('uid-b', 'futura', 0));
  });

  it('bloquea el voto después del cierre', async () => {
    await seedEncuesta('cerrada', { fechaCierre: Timestamp.fromMillis(Date.now() - 3_600_000) });
    await assertFails(votar('uid-b', 'cerrada', 0));
  });

  it('permite votar dentro de la ventana', async () => {
    await seedEncuesta('abierta', {
      fechaInicio: Timestamp.fromMillis(Date.now() - 3_600_000),
      fechaCierre: Timestamp.fromMillis(Date.now() + 3_600_000),
    });
    await assertSucceeds(votar('uid-b', 'abierta', 0));
  });

  it('sin fechas configuradas no restringe', async () => {
    await seedEncuesta('sin-ventana');
    await assertSucceeds(votar('uid-b', 'sin-ventana', 0));
  });
});

// ---------------------------------------------------------------------------
// Restricciones por carrera y por código
// ---------------------------------------------------------------------------

describe('restricciones de voto', () => {
  // lower() de las reglas no pasa a minúscula las vocales acentuadas (Í); no importa porque
  // la app guarda la carrera con el nombre canónico de CatalogoUnamad.normalizarCarrera.
  it('carrera: vota quien es de la carrera (sin distinguir mayúsculas)', async () => {
    await seedEncuesta('enf', { carreraRestringida: 'Enfermería' });
    await seedUsuario('uid-a', { carrera: 'enfermería' });
    await assertSucceeds(votar('uid-a', 'enf', 0));
  });

  it('carrera: no vota quien es de otra carrera', async () => {
    await seedEncuesta('enf', { carreraRestringida: 'Enfermería' });
    await seedUsuario('uid-a', { carrera: 'Ecoturismo' });
    await assertFails(votar('uid-a', 'enf', 0));
  });

  it('carrera: no vota quien no tiene perfil', async () => {
    await seedEncuesta('enf', { carreraRestringida: 'Enfermería' });
    await assertFails(votar('uid-a', 'enf', 0));
  });

  it('códigos: vota un código de la lista', async () => {
    await seedEncuesta('padron', { codigosPermitidosLista: ['20231234'] });
    await seedUsuario('uid-a', { codigoUniversitario: '20231234' });
    await assertSucceeds(votar('uid-a', 'padron', 0));
  });

  it('códigos: vota quien coincide con un prefijo de 4 a 6 caracteres', async () => {
    await seedEncuesta('pref4', { codigosPermitidosLista: ['2022'] });
    await seedUsuario('uid-a', { codigoUniversitario: '20221111' });
    await assertSucceeds(votar('uid-a', 'pref4', 0));

    await seedEncuesta('pref6', { codigosPermitidosLista: ['202301'] });
    await seedUsuario('uid-b', { codigoUniversitario: '20230155' });
    await assertSucceeds(votar('uid-b', 'pref6', 0));
  });

  it('códigos: no vota un código fuera de la lista', async () => {
    await seedEncuesta('padron', { codigosPermitidosLista: ['2022', '20231234'] });
    await seedUsuario('uid-a', { codigoUniversitario: '20239999' });
    await assertFails(votar('uid-a', 'padron', 0));
  });

  it('códigos: no vota quien no tiene código', async () => {
    await seedEncuesta('padron', { codigosPermitidosLista: ['2022'] });
    await seedUsuario('uid-a', { codigoUniversitario: '' });
    await assertFails(votar('uid-a', 'padron', 0));
  });

  it('carrera y códigos a la vez: hay que cumplir los dos', async () => {
    await seedEncuesta('ambas', { carreraRestringida: 'Enfermería', codigosPermitidosLista: ['2022'] });
    await seedUsuario('uid-a', { carrera: 'Enfermería', codigoUniversitario: '20231111' });
    await assertFails(votar('uid-a', 'ambas', 0));
    await seedUsuario('uid-b', { carrera: 'Enfermería', codigoUniversitario: '20221111' });
    await assertSucceeds(votar('uid-b', 'ambas', 0));
  });

  it('el creador siempre puede votar en su encuesta', async () => {
    await seedEncuesta('propia', { carreraRestringida: 'Enfermería', codigosPermitidosLista: ['2022'] });
    await assertSucceeds(votar(CREADOR, 'propia', 0));
  });
});

// ---------------------------------------------------------------------------
// Voto secreto: quién votó vs. qué se votó
// ---------------------------------------------------------------------------

describe('voto secreto', () => {
  beforeEach(async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
  });

  it('un estudiante no puede leer el registro de voto de otro', async () => {
    await assertFails(getDoc(doc(dbFor('uid-a'), 'encuestas', 'enc', 'votos', 'uid-b')));
  });

  it('un estudiante no puede listar quién votó', async () => {
    await assertFails(getDocs(collection(dbFor('uid-a'), 'encuestas', 'enc', 'votos')));
  });

  it('cada uno puede comprobar si ya votó', async () => {
    await assertSucceeds(getDoc(doc(dbFor('uid-b'), 'encuestas', 'enc', 'votos', 'uid-b')));
  });

  it('el creador y el admin ven quién votó', async () => {
    await seedAdmin('uid-admin');
    await assertSucceeds(getDocs(collection(dbFor(CREADOR), 'encuestas', 'enc', 'votos')));
    await assertSucceeds(getDocs(collection(dbFor('uid-admin'), 'encuestas', 'enc', 'votos')));
  });

  it('cualquier estudiante puede leer las papeletas para ver resultados', async () => {
    const snap = await assertSucceeds(getDocs(collection(dbFor('uid-a'), 'encuestas', 'enc', 'papeletas')));
    assert.equal(snap.size, 1);
    assert.deepEqual(Object.keys(snap.docs[0].data()), ['respuestas']);
  });

  it('nadie puede modificar una papeleta', async () => {
    await seedAdmin('uid-admin');
    await assertFails(
      updateDoc(doc(dbFor('uid-admin'), 'encuestas', 'enc', 'papeletas', '1'), {
        respuestas: { p1: ['a2'] },
      }),
    );
  });
});

// ---------------------------------------------------------------------------
// Preguntas congeladas y reinicio de votos
// ---------------------------------------------------------------------------

describe('preguntas congeladas y reinicio', () => {
  it('el creador puede editar las preguntas mientras no hay votos', async () => {
    await seedEncuesta('enc');
    await assertSucceeds(updateDoc(doc(dbFor(CREADOR), 'encuestas', 'enc'), { preguntas: [] }));
  });

  it('no se pueden editar las preguntas cuando ya existen votos', async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    await assertFails(updateDoc(doc(dbFor(CREADOR), 'encuestas', 'enc'), { preguntas: [] }));
  });

  it('ni el admin puede editar las preguntas con votos', async () => {
    await seedAdmin('uid-admin');
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    await assertFails(updateDoc(doc(dbFor('uid-admin'), 'encuestas', 'enc'), { preguntas: [] }));
  });

  it('el creador no puede poner el contador en un valor arbitrario', async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    await assertFails(updateDoc(doc(dbFor(CREADOR), 'encuestas', 'enc'), { totalVotos: 7 }));
  });

  it('no se borran votos ni papeletas sin reiniciar antes el contador', async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    const db = dbFor(CREADOR);
    await assertFails(deleteDoc(doc(db, 'encuestas', 'enc', 'votos', 'uid-b')));
    await assertFails(deleteDoc(doc(db, 'encuestas', 'enc', 'papeletas', '1')));
  });

  it('reinicio completo: contador a 0, borrar todo y volver a votar', async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    const db = dbFor(CREADOR);
    await assertSucceeds(updateDoc(doc(db, 'encuestas', 'enc'), { totalVotos: 0, activa: false }));
    await assertSucceeds(deleteDoc(doc(db, 'encuestas', 'enc', 'votos', 'uid-b')));
    await assertSucceeds(deleteDoc(doc(db, 'encuestas', 'enc', 'papeletas', '1')));
    await assertSucceeds(updateDoc(doc(db, 'encuestas', 'enc'), { activa: true }));
    await assertSucceeds(votar('uid-b', 'enc', 0));
  });

  it('otro estudiante no puede reiniciar ni borrar', async () => {
    await seedEncuesta('enc');
    await votar('uid-b', 'enc', 0);
    const db = dbFor('uid-a');
    await assertFails(updateDoc(doc(db, 'encuestas', 'enc'), { totalVotos: 0 }));
    await assertFails(deleteDoc(doc(db, 'encuestas', 'enc', 'papeletas', '1')));
  });
});

describe('config/app (creación de encuestas)', () => {
  it('un estudiante no puede modificar config/app', async () => {
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'config', 'app'), { soloAdminsCreanEncuestas: true }),
    );
  });

  it('un admin puede activar y desactivar soloAdminsCreanEncuestas', async () => {
    await seedAdmin('uid-admin');
    await assertSucceeds(
      setDoc(doc(dbFor('uid-admin'), 'config', 'app'), { soloAdminsCreanEncuestas: true }),
    );
    await assertSucceeds(getDoc(doc(dbFor('uid-a'), 'config', 'app')));
    await assertSucceeds(
      setDoc(doc(dbFor('uid-admin'), 'config', 'app'), { soloAdminsCreanEncuestas: false }),
    );
  });

  it('si soloAdminsCreanEncuestas es true, un estudiante no puede crear encuestas pero un admin sí', async () => {
    await seedAdmin('uid-admin');
    await setDoc(doc(dbFor('uid-admin'), 'config', 'app'), { soloAdminsCreanEncuestas: true });

    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'encuestas', 'enc-est'), encuestaBase({ creadorUid: 'uid-a' })),
    );
    await assertSucceeds(
      setDoc(
        doc(dbFor('uid-admin'), 'encuestas', 'enc-adm'),
        encuestaBase({ creadorUid: 'uid-admin' }),
      ),
    );
  });
});

// ---------------------------------------------------------------------------
// reportes_suplantacion
// ---------------------------------------------------------------------------

describe('reportes de suplantación', () => {
  function reporte(uid, codigo, extra = {}) {
    return {
      codigo,
      uidReclamante: uid,
      nombre: 'Dueño Real',
      email: `${uid}@unamad.edu.pe`,
      carrera: 'Enfermería',
      fecha: serverTimestamp(),
      estado: 'pendiente',
      ...extra,
    };
  }

  async function codigoTomadoPor(uid, codigo) {
    await seedSinReglas((db) =>
      setDoc(doc(db, 'codigos_registrados', codigo), { uid, fechaRegistro: 1 }),
    );
  }

  it('el dueño real puede reportar un código tomado por otra cuenta', async () => {
    await codigoTomadoPor('uid-impostor', '202201');
    await assertSucceeds(
      setDoc(doc(dbFor('uid-a'), 'reportes_suplantacion', '202201_uid-a'), reporte('uid-a', '202201')),
    );
  });

  it('no se puede reportar un código libre ni uno propio', async () => {
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'reportes_suplantacion', '202201_uid-a'), reporte('uid-a', '202201')),
    );
    await codigoTomadoPor('uid-a', '202202');
    await assertFails(
      setDoc(doc(dbFor('uid-a'), 'reportes_suplantacion', '202202_uid-a'), reporte('uid-a', '202202')),
    );
  });

  it('no se puede reportar en nombre de otro ni con un ID que no corresponde', async () => {
    await codigoTomadoPor('uid-impostor', '202201');
    const db = dbFor('uid-a');
    await assertFails(
      setDoc(doc(db, 'reportes_suplantacion', '202201_uid-b'), reporte('uid-b', '202201')),
    );
    await assertFails(
      setDoc(doc(db, 'reportes_suplantacion', 'otro-id'), reporte('uid-a', '202201')),
    );
  });

  it('el reporte nace pendiente y el reclamante no puede cambiarlo', async () => {
    await codigoTomadoPor('uid-impostor', '202201');
    const db = dbFor('uid-a');
    const ref = doc(db, 'reportes_suplantacion', '202201_uid-a');
    await assertFails(setDoc(ref, reporte('uid-a', '202201', { estado: 'resuelto' })));
    await assertSucceeds(setDoc(ref, reporte('uid-a', '202201')));
    await assertFails(updateDoc(ref, { estado: 'resuelto' }));
  });

  it('el reclamante lee solo su reporte; el admin los lista y los resuelve', async () => {
    await codigoTomadoPor('uid-impostor', '202201');
    await setDoc(
      doc(dbFor('uid-a'), 'reportes_suplantacion', '202201_uid-a'),
      reporte('uid-a', '202201'),
    );
    await assertSucceeds(getDoc(doc(dbFor('uid-a'), 'reportes_suplantacion', '202201_uid-a')));
    await assertFails(getDoc(doc(dbFor('uid-b'), 'reportes_suplantacion', '202201_uid-a')));
    await assertFails(getDocs(collection(dbFor('uid-a'), 'reportes_suplantacion')));

    await seedAdmin('uid-admin');
    const admin = dbFor('uid-admin');
    await assertSucceeds(getDocs(collection(admin, 'reportes_suplantacion')));
    await assertSucceeds(
      updateDoc(doc(admin, 'reportes_suplantacion', '202201_uid-a'), { estado: 'resuelto' }),
    );
  });
});
