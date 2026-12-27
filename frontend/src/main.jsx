import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import { keepPages } from './lib/pages.js';

createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);

keepPages();
