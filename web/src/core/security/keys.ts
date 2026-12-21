import { Unverifiable } from "../api/client";
import type {
  DisplayDay,
  EncryptedDay,
  Grant,
  ProofRequest,
  PublicDevice,
  View,
} from "../api/schema";
import type { VaultCommand, ReaderCommand } from "./messages";
class Endpoint<Command> {
  private readonly tasks = new Map<
    number,
    { finish: (result: unknown) => void; fail: () => void }
  >();
  private closed = false;
  private sequence = 0;
  constructor(private readonly worker: Worker) {
    worker.onmessage = ({ data }) => {
      const task = this.tasks.get(data.id);
      if (!task) return;
      if (data.failed) task.fail();
      else task.finish(data.result);
    };
    worker.onerror = (event) => {
      event.preventDefault();
      this.close();
    };
    worker.onmessageerror = () => this.close();
  }
  protected call<T>(command: Command, transfer: Transferable[] = []): Promise<T> {
    if (this.closed) return Promise.reject(new Unverifiable());
    const id = ++this.sequence;
    return new Promise<T>((resolve, reject) => {
      const clear = () => {
        clearTimeout(timer);
        this.tasks.delete(id);
      };
      const fail = () => {
        clear();
        reject(new Unverifiable());
      };
      const timer = setTimeout(fail, 12000);
      this.tasks.set(id, {
        finish: (result) => {
          clear();
          resolve(result as T);
        },
        fail,
      });
      try {
        this.worker.postMessage({ id, command }, transfer);
      } catch {
        fail();
      }
    });
  }
  close() {
    this.closed = true;
    this.worker.terminate();
    for (const task of this.tasks.values()) task.fail();
  }
}

export class Reader extends Endpoint<ReaderCommand> {
  constructor() {
    super(
      new Worker(new URL("./reader.worker.ts", import.meta.url), {
        type: "module",
        name: "family-view",
      }),
    );
  }
  receive(port: MessagePort) {
    return this.call<boolean>({ op: "receive", port }, [port]);
  }
  sign(request: ProofRequest) {
    return this.call<string>({ op: "sign", request });
  }
  display(items: EncryptedDay[]) {
    return this.call<DisplayDay[]>({ op: "display", items });
  }
}
export class Vault extends Endpoint<VaultCommand> {
  constructor() {
    super(
      new Worker(new URL("./vault.worker.ts", import.meta.url), {
        type: "module",
        name: "family-device",
      }),
    );
  }
  known(account: string) {
    return this.call<boolean>({ op: "known", account });
  }
  unlock(account: string, phrase: string, setup: boolean) {
    return this.call<PublicDevice>({ op: "unlock", account, phrase, setup });
  }
  sign(request: ProofRequest) {
    return this.call<string>({ op: "sign", request });
  }
  pair(grant: Grant, confirm?: string) {
    return this.call<{ hash: string; paired: boolean }>({ op: "pair", grant, confirm });
  }
  async bind(view: View, reader: Reader) {
    const channel = new MessageChannel();
    await Promise.all([
      this.call<boolean>({ op: "connect", view, port: channel.port1 }, [channel.port1]),
      reader.receive(channel.port2),
    ]);
  }
}
