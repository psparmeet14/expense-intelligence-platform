import { apiFetch } from './http.js';

/** The single user profile. GET is demo-readable; PATCH is owner-only (403 for demo). */
export const getProfile = () => apiFetch('/api/profile');

export const updateProfile = (body) => apiFetch('/api/profile', { method: 'PATCH', body });
