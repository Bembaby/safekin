import { z } from "zod";

// Configure the page and the vault worker before either creates an object schema.
// Even a caught eval probe raises a violation under SafeKin's content security policy.
z.config({ jitless: true });

export { z };
