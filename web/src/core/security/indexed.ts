import { Unverifiable } from "../api/client";

export interface Protected {
  iv: Uint8Array<ArrayBuffer>;
  value: ArrayBuffer;
}

const dbName = "safekin-family-trial-1";
async function access<T>(
  write: boolean,
  run: (table: IDBObjectStore, finish: (result: T) => void) => void,
) {
  const request = indexedDB.open(dbName, 1);
  const db = await new Promise<IDBDatabase>((resolve, reject) => {
    let failed = false;
    request.onupgradeneeded = () => request.result.createObjectStore("protected");
    request.onsuccess = () => (failed ? request.result.close() : resolve(request.result));
    request.onerror = request.onblocked = () => {
      failed = true;
      reject(new Unverifiable());
    };
  });
  try {
    return await new Promise<T>((resolve, reject) => {
      const tx = db.transaction("protected", write ? "readwrite" : "readonly");
      let answer: { result: T } | undefined;
      tx.oncomplete = () => (answer ? resolve(answer.result) : reject(new Unverifiable()));
      tx.onerror = tx.onabort = () => reject(new Unverifiable());
      run(tx.objectStore("protected"), (result) => {
        answer = { result };
      });
    });
  } finally {
    db.close();
  }
}

export function store<T>(id: string, value?: T): Promise<T | undefined> {
  return access<T | undefined>(value !== undefined, (table, finish) => {
    const action = value === undefined ? table.get(id) : table.add(value, id);
    action.onsuccess = () => finish(value === undefined ? action.result : value);
  });
}

const same = (first: Uint8Array, second: Uint8Array) =>
  first.byteLength === second.byteLength && first.every((value, index) => value === second[index]);

// Encryption happens before this transaction. Compare and replace together inside the IDB callback,
// so another tab cannot restore a version that has already been superseded.
export function replace(id: string, expected: Protected, updated: Protected) {
  return access<boolean>(true, (table, finish) => {
    const current = table.get(id);
    current.onsuccess = () => {
      const actual = current.result as Protected | undefined;
      if (
        !actual ||
        !same(expected.iv, actual.iv) ||
        !same(new Uint8Array(expected.value), new Uint8Array(actual.value))
      ) {
        finish(false);
        return;
      }
      table.put(updated, id);
      finish(true);
    };
  });
}
