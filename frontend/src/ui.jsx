import { useCallback, useEffect, useState } from 'react';
import { api, errMsg } from './api';

/** Loads a paginated Spring Page from `path` with filters. */
export function useList(path, params = {}) {
  const [data, setData] = useState({ content: [], totalPages: 0 });
  const [page, setPage] = useState(0);
  const [err, setErr] = useState('');
  const key = JSON.stringify(params);
  const load = useCallback(
    () => api.get(path, { params: { ...params, page, size: 8 } }).then((r) => { setData(r.data); setErr(''); }).catch((e) => setErr(errMsg(e))),
    [path, page, key], // eslint-disable-line react-hooks/exhaustive-deps
  );
  useEffect(() => { load(); }, [load]);
  return { rows: data.content, totalPages: data.totalPages, page, setPage, load, err };
}

/** Runs an API call, shows server error messages, then reloads the list. */
export function useAct(reload) {
  const [msg, setMsg] = useState('');
  const act = async (fn) => {
    try { const r = await fn(); setMsg(''); reload(); return r; } catch (e) { setMsg(errMsg(e)); }
  };
  return [msg, act];
}

export const Pager = ({ page, setPage, totalPages }) => (
  <div className="pager">
    <button disabled={page === 0} onClick={() => setPage(page - 1)}>Prev</button>
    <span>Page {page + 1} / {Math.max(totalPages, 1)}</span>
    <button disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>Next</button>
  </div>
);

export const Badge = ({ s }) => <span className={`badge ${s}`}>{s}</span>;

export function History({ kind, id, onClose }) {
  const [rows, setRows] = useState([]);
  useEffect(() => { api.get(`/api/${kind}/${id}/history`).then((r) => setRows(r.data)); }, [kind, id]);
  return (
    <div className="card">
      <b>Status history #{id}</b> <button onClick={onClose}>Close</button>
      <ul>{rows.map((h) => <li key={h.id}>{h.createdAt?.replace('T', ' ').slice(0, 19)}: {h.fromStatus || '-'} → {h.toStatus} (user {h.actorId}) {h.note}</li>)}</ul>
    </div>
  );
}

export function useStations() {
  const [st, setSt] = useState([]);
  useEffect(() => { api.get('/api/stations').then((r) => setSt(r.data)); }, []);
  return [st, (id) => st.find((s) => s.id === id)?.code ?? id];
}
