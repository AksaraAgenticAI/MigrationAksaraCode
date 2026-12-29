import {DurableObject} from "cloudflare:workers";

// Keep the existing ledger contract while moving compare-and-swap into one storage transaction.
export class GatewayLedger extends DurableObject {
  async read(key) {
    return (await this.ctx.storage.get(key)) ?? null;
  }

  async write(key, data, {onlyIfMatch, onlyIfNew} = {}) {
    return this.ctx.storage.transaction(async txn => {
      const previous = await txn.get(key);
      if ((onlyIfNew && previous) || (onlyIfMatch && previous?.etag !== onlyIfMatch)) {
        return {modified: false};
      }
      const etag = crypto.randomUUID();
      await txn.put(key, {data, etag});
      return {modified: true, etag};
    });
  }
}
