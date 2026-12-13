import { Navigate, NavLink, Route, Routes } from 'react-router-dom';
import { api, getUser } from './api';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import Bookings from './pages/Bookings';
import Orders from './pages/Orders';
import NewBooking from './pages/NewBooking';

const ADMINS = ['SUPER_ADMIN', 'STATION_ADMIN'];
// path -> [label, allowed roles]. The same table drives the menu and the route guard.
const PAGES = {
  '/dashboard': ['Dashboard', [...ADMINS, 'KITCHEN_OR_STORE_ADMIN'], <Dashboard />],
  '/book': ['Book coolie', ['PASSENGER'], <NewBooking />],
  '/bookings': ['Bookings', [...ADMINS, 'SERVICE_PARTNER', 'PASSENGER'], <Bookings />],
  '/orders': ['Food & grocery', [...ADMINS, 'KITCHEN_OR_STORE_ADMIN', 'SERVICE_PARTNER', 'PASSENGER'], <Orders />],
};

export default function App() {
  const user = getUser();
  if (!user) return <Routes><Route path="*" element={<Login />} /></Routes>;
  const mine = Object.entries(PAGES).filter(([, [, roles]]) => roles.includes(user.role));
  const logout = async () => { try { await api.post('/api/auth/logout'); } catch { /* ignore */ } localStorage.removeItem('user'); location.href = '/login'; };
  return (
    <>
      <header>
        <b>RailServe</b>
        <nav>{mine.map(([p, [label]]) => <NavLink key={p} to={p}>{label}</NavLink>)}</nav>
        <span className="who">{user.name} · {user.role}</span>
        <button onClick={logout}>Logout</button>
      </header>
      <main>
        <Routes>
          {mine.map(([p, [, , el]]) => <Route key={p} path={p} element={el} />)}
          <Route path="*" element={<Navigate to={mine[0][0]} replace />} />
        </Routes>
      </main>
    </>
  );
}
