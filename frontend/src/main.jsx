import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import { startLook } from './lib/look.js';
import { keepPages } from './lib/pages.js';

startLook();
createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);

keepPages();
