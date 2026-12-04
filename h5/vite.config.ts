import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

export default defineConfig({
  base: "/h5/",
  plugins: [vue()],
  server: {
    proxy: {
      "/logins": "http://localhost:8080",
      "/home": "http://localhost:8080",
      "/directories": "http://localhost:8080",
      "/files": "http://localhost:8080",
      "/search": "http://localhost:8080",
      "/tags": "http://localhost:8080",
      "/accounts": "http://localhost:8080",
      "/sources": "http://localhost:8080",
    },
  },
});
