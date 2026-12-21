import { Unverifiable } from "../api/client";
import { serve, type ReaderCommand, type ChannelCredentials } from "./messages";
import { sign, decryptDays, validView, validTarget, type Checkpoints } from "./protocol";

let keys: ChannelCredentials | undefined;
let channel: MessagePort | undefined;
let displaying = false;

async function confirm(port: MessagePort, checkpoints: Checkpoints) {
  return new Promise<void>((resolve, reject) => {
    const fail = () => {
      port.close();
      channel = undefined;
      reject(new Unverifiable());
    };
    const timer = setTimeout(fail, 10000);
    port.onmessageerror = () => {
      clearTimeout(timer);
      fail();
    };
    port.onmessage = ({ data }) => {
      clearTimeout(timer);
      port.onmessage = null;
      if (data === true) resolve();
      else fail();
    };
    port.postMessage(checkpoints);
  });
}
serve<ReaderCommand>(async (command) => {
  if (command.op === "receive") {
    if (keys) throw new Unverifiable();
    return new Promise<boolean>((resolve, reject) => {
      command.port.onmessage = ({ data }: { data: ChannelCredentials }) => {
        command.port.onmessage = null;
        if (data.proof.extractable || data.recipient.extractable) {
          command.port.close();
          reject(new Unverifiable());
          return;
        }
        channel = command.port;
        keys = data;
        resolve(true);
      };
    });
  }
  if (!keys) throw new Unverifiable();
  validView(keys.view);
  if (command.op === "sign") {
    validTarget(keys.view, command.request);
    return sign(keys.view.grant.deviceId, keys.proof, command.request);
  }
  if (command.op === "display") {
    if (displaying || !channel) throw new Unverifiable();
    displaying = true;
    try {
      const next = new Map(keys.checkpoints);
      const rows = await decryptDays(keys.view, command.items, keys.recipient, next);
      await confirm(channel, next);
      validView(keys.view);
      keys.checkpoints = next;
      return rows;
    } finally {
      displaying = false;
    }
  }
  throw new Unverifiable();
});
