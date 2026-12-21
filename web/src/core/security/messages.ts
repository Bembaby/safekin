import type { Checkpoints } from "./protocol";
import type { Grant, ProofRequest, View, EncryptedDay } from "../api/schema";
export type VaultCommand =
  | { op: "known"; account: string }
  | { op: "unlock"; account: string; phrase: string; setup: boolean }
  | { op: "sign"; request: ProofRequest }
  | { op: "pair"; grant: Grant; confirm?: string }
  | { op: "connect"; view: View; port: MessagePort };
export type ReaderCommand =
  | { op: "receive"; port: MessagePort }
  | { op: "sign"; request: ProofRequest }
  | { op: "display"; items: EncryptedDay[] };
export type ChannelCredentials = {
  view: View;
  proof: CryptoKey;
  recipient: CryptoKey;
  checkpoints: Checkpoints;
};
export function serve<T>(run: (command: T) => Promise<unknown>) {
  self.onmessage = async ({ data }: { data: { id: number; command: T } }) => {
    const id = data.id;
    try {
      const result = await run(data.command);
      self.postMessage({ id, result });
    } catch {
      self.postMessage({ id, failed: true });
    }
  };
}
