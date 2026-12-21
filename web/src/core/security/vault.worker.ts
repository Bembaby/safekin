import { Unverifiable } from "../api/client";
import { known, unlock, type OpenKeys } from "./keystore";
import { openRevisions, checkPairing } from "./revisions";
import { serve, type VaultCommand, type ChannelCredentials } from "./messages";
import { sign, validView } from "./protocol";

let vault: OpenKeys | undefined;
serve<VaultCommand>(async (command) => {
  if (command.op === "known") return known(command.account);
  if (command.op === "unlock") {
    if (vault) throw new Unverifiable();
    vault = await unlock(command.account, command.phrase, command.setup);
    return vault.device;
  }
  if (!vault) throw new Unverifiable();
  switch (command.op) {
    case "sign": {
      const q = command.request;
      if (q.target !== "/dashboard/api/v1/invitations/redeem" || q.method !== "POST" || !q.body)
        throw new Unverifiable();
      const body = JSON.parse(q.body);
      const expected = JSON.stringify({
        code: body.code,
        notice: "family-trial-v1",
        ...vault.device,
      });
      if (
        q.body !== expected ||
        typeof body.code !== "string" ||
        !/^[A-Za-z0-9_-]{43}$/.test(body.code) ||
        q.streamId !== undefined
      )
        throw new Unverifiable();
      return sign(vault.device.deviceId, vault.proof, q);
    }
    case "pair":
      return checkPairing(vault, command.grant, command.confirm);
    case "connect": {
      validView(command.view);
      const revisions = await openRevisions(vault, command.view);
      const transmission: ChannelCredentials = {
        view: command.view,
        proof: vault.proof,
        recipient: vault.recipient,
        checkpoints: revisions.checkpoints,
      };
      const port = command.port;
      port.onmessage = async ({ data }) => {
        try {
          await revisions.commit(data);
          port.postMessage(true);
        } catch {
          port.postMessage(false);
          port.close();
        }
      };
      port.onmessageerror = () => port.close();
      port.postMessage(transmission);
      return true;
    }
  }
});
