import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
export default defineConfig({base:process.env.GITHUB_PAGES==='true'?'/ohtas-field-fire-pilot/':'/',plugins:[react()],server:{proxy:{'/api':'http://localhost:8080'}}});
