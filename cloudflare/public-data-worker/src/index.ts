import { handlePublicDataRequest } from "./publicData.ts";
import rawPayload from "../config/public-data.v1.json";

// Wrangler's Text rule (wrangler.toml) bundles this JSON file as its raw string.
const payloadText = rawPayload as unknown as string;

export default {
  async fetch(request: Request): Promise<Response> {
    return handlePublicDataRequest(request, payloadText);
  },
};
