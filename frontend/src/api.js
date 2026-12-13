import axios from 'axios';

export const api = axios.create({ baseURL: import.meta.env.VITE_API_URL || 'http://localhost:8080' });
export const getUser = () => JSON.parse(localStorage.getItem('user') || 'null');
export const errMsg = (e) => e.response?.data?.message || e.message;

api.interceptors.request.use((c) => {
  const u = getUser();
  if (u) c.headers.Authorization = `Bearer ${u.token}`;
  return c;
});
const signOut = () => { localStorage.removeItem('user'); location.href = '/login'; return Promise.reject(new Error('Session expired')); };
let refreshing = null; // one refresh at a time; parallel 401s share it (refresh tokens are single-use)
api.interceptors.response.use((r) => r, async (e) => {
  const cfg = e.config;
  if (e.response?.status !== 401 || cfg.url.includes('/auth/') || cfg._retried) return Promise.reject(e);
  const u = getUser();
  if (!u?.refreshToken) return signOut();
  cfg._retried = true;
  try {
    refreshing = refreshing || axios.post(`${api.defaults.baseURL}/api/auth/refresh`, { refreshToken: u.refreshToken }).finally(() => { refreshing = null; });
    const { data } = await refreshing;
    localStorage.setItem('user', JSON.stringify(data));
    cfg.headers.Authorization = `Bearer ${data.token}`;
    return api(cfg);
  } catch { return signOut(); }
});
