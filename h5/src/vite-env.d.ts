/// <reference types="vite/client" />

interface OnlyOfficeInstance {
  destroyEditor(): void;
}

declare global {
  interface Window {
    DocsAPI?: {
      DocEditor: new (placeholder: string, config: Record<string, unknown>) => OnlyOfficeInstance;
    };
  }
}

export {};
