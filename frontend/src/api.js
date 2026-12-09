import axios from 'axios';

export const api = axios.create({ baseURL: import.meta.env.VITE_API_URL || 'http://localhost:8080' });
export const getUser = () => JSON.parse(localStorage.getItem('user') || 'null');
export const errMsg = (e) => e.response?.data?.message || e.message;

api.interceptors.request.use((c) => {
  const u = getUser();
  if (u) c.headers.Authorization = `Bearer ${u.token}`;
  return c;
});
api.interceptors.response.use((r) => r, (e) => {
  if (e.response?.status === 401 && !e.config.url.includes('/auth/')) { // expired/invalid token
    localStorage.removeItem('user');
    location.href = '/login';
  }
  return Promise.reject(e);
});
