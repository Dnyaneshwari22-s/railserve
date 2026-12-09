import { useState } from 'react';
import { api, errMsg } from '../api';

export default function Login() {
  const [f, setF] = useState({ name: '', email: '', password: '' });
  const [reg, setReg] = useState(false);
  const [err, setErr] = useState('');
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });

  const submit = async (e) => {
    e.preventDefault();
    try {
      const { data } = await api.post(reg ? '/api/auth/register' : '/api/auth/login', f);
      localStorage.setItem('user', JSON.stringify(data));
      location.href = '/';
    } catch (x) { setErr(errMsg(x)); }
  };

  return (
    <form className="card login" onSubmit={submit}>
      <h2>RailServe {reg ? 'Register' : 'Login'}</h2>
      {reg && <input placeholder="Name" value={f.name} onChange={set('name')} required />}
      <input type="email" placeholder="Email" value={f.email} onChange={set('email')} required />
      <input type="password" placeholder="Password (min 8)" value={f.password} onChange={set('password')} required />
      {err && <p className="err">{err}</p>}
      <button>{reg ? 'Create passenger account' : 'Login'}</button>
      <a href="#" onClick={(e) => { e.preventDefault(); setReg(!reg); setErr(''); }}>{reg ? 'Have an account? Login' : 'New passenger? Register'}</a>
      <small>Demo: passenger@ / admin.ndls@ / kitchen.ndls@ / coolie1@ / delivery1@ railserve.test</small>
    </form>
  );
}
