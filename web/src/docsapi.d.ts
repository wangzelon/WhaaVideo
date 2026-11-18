import type { OnlyOfficeInstance } from "./types";

declare global {
  interface Window {
    DocsAPI?: {
      DocEditor: new (
        placeholder: string,
        config: Record<string, unknown>,
      ) => OnlyOfficeInstance;
    };
  }
}

export {};
