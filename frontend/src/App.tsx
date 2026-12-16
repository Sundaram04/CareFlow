import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Activity, ArrowRight, BookOpen, CalendarDays, CheckCircle2, ChevronRight, Clock3, FileText, HeartHandshake,
  Inbox, LayoutDashboard, Menu, MessageCircle, RefreshCw, Search, ShieldCheck, Sparkles, Users, X } from 'lucide-react';
import { api, type Briefing, type Case, type Citation, type Offer, type Shift, type State } from './api';
import { agencyDate, caseActions } from './recovery';
import { AccessPanel, AccountForm, roleNames } from './Access';
import './workspace.css';
import './access.css';

const pages = [
  { key: 'overview', label: 'Overview', icon: LayoutDashboard },
  { key: 'cases', label: 'Recovery cases', icon: Inbox },
  { key: 'schedule', label: 'Schedule', icon: CalendarDays },
  { key: 'team', label: 'Care team', icon: Users },
  { key: 'knowledge', label: 'Knowledge base', icon: BookOpen },
  { key: 'inbox', label: 'My offers', icon: Inbox },
  { key: 'access', label: 'Agency access', icon: ShieldCheck },
] as const;
type Page = typeof pages[number]['key'];
type Action = (task: () => Promise<State>, message: string) => Promise<State | undefined>;
const labels: Record<string, string> = {
  OPEN: 'Open', OUTREACH: 'Outreach', AWAITING_APPROVAL: 'Needs approval', NEEDS_REVIEW: 'Needs review',
  ESCALATED: 'Escalated', ASSIGNED: 'Covered', ACTIVE: 'Active', DRAFT: 'Draft', CANCELLED: 'Cancelled',
  SCHEDULED: 'Scheduled', ACCEPTED: 'Accepted', DECLINED: 'Declined', QUEUED: 'Queued',
  DELIVERED: 'Delivered', NO_RESPONSE: 'No response', CLOSED: 'Closed', RETIRED: 'Retired', UNAVAILABLE: 'Unavailable',
};

function Status({ value }: { value: string }) {
  return <span className={'status status-' + value.toLowerCase().replaceAll('_', '-')}><i />{labels[value] || value}</span>;
}

function Avatar({ name, number = 0 }: { name: string; number?: number }) {
  return <span className={'avatar avatar-' + number % 4}>{name.split(/\s+/).map(part => part[0]).join('').slice(0, 2)}</span>;
}

function field(event: FormData, name: string) { return String(event.get(name) || '').trim(); }
function utc(value: string) { return new Date(value + 'Z').toISOString(); }

export default function App() {
  const [data, setData] = useState<State>();
  const [page, setPage] = useState<Page>('overview');
  const [selected, setSelected] = useState<string>();
  const [query, setQuery] = useState('');
  const [menu, setMenu] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [replyTo, setReplyTo] = useState<Pick<Offer, 'id' | 'caregiverName'>>();
  const [policyId, setPolicyId] = useState<string>();
  const [accountOpen, setAccountOpen] = useState(false);
  const [accountLink, setAccountLink] = useState(() => new URLSearchParams(window.location.hash.slice(1)));
  const firstLoad = useRef(true);

  const acceptState = useCallback((state: State) => {
    setData(state);
    setSelected(id => state.cases.some(item => item.id === id) ? id : state.cases[0]?.id);
  }, []);

  const load = useCallback(async () => {
    try {
      const state = await api.load();
      acceptState(state);
      if (firstLoad.current && !state.demoAvailable) setPage('cases');
      firstLoad.current = false;
      setError('');
    }
    catch (problem) { setError(problem instanceof Error ? problem.message : 'Could not load the agency'); }
  }, [acceptState]);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (!data?.writable || busy) return;
    let cancelled = false;
    const timer = window.setInterval(async () => {
      try { const next = await api.load(); if (!cancelled) acceptState(next); }
      catch { /* Keep the last verified workspace visible during a transient disconnect. */ }
    }, 2500);
    return () => { cancelled = true; window.clearInterval(timer); };
  }, [acceptState, data?.writable, busy]);

  const run: Action = async (task, message) => {
    setBusy(true);
    setNotice('');
    setError('');
    try {
      const state = await task();
      acceptState(state);
      setNotice(message);
      return state;
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : 'Action failed');
    } finally {
      setBusy(false);
    }
  };

  const active = data?.cases.filter(item => !['ASSIGNED', 'ESCALATED'].includes(item.status)) || [];
  const role = data?.principal?.role;
  const coordinator = role === 'COORDINATOR';
  const admin = role === 'ADMIN';
  const visiblePages = pages.filter(item => role === 'CAREGIVER'
    ? item.key === 'inbox' || item.key === 'schedule'
    : item.key !== 'inbox' && (item.key !== 'access' || admin));
  const currentPage = visiblePages.some(item => item.key === page) ? page : visiblePages[0].key;
  const openCase = data?.cases.find(item => item.id === selected);
  const shiftFor = (recovery: Case) => data?.shifts.find(shift => shift.id === recovery.shiftId);
  const date = (value: string) => data ? agencyDate(value, data.agency.timeZone) : '';
  const navigate = (next: Page) => { setPage(next); setMenu(false); };
  const switchPersona = async (id: string) => {
    const next = await run(() => api.persona(id), 'Demo role changed.');
    if (!next?.principal) return;
    setReplyTo(undefined);
    navigate(next.principal.role === 'ADMIN' ? 'access' : next.principal.role === 'CAREGIVER' ? 'inbox' : 'cases');
  };
  const viewCase = (id: string) => { setSelected(id); navigate('cases'); };
  const viewPolicy = (id: string) => { setPolicyId(id); navigate('knowledge'); };
  const cancel = async (shift: Shift) => {
    const next = await run(() => api.cancel(shift.id), 'Shift cancelled. Recovery case opened.');
    const recovery = next?.cases.find(item => item.shiftId === shift.id);
    if (recovery) viewCase(recovery.id);
  };

  return <div className="app">
    <aside className={'sidebar ' + (menu ? 'open' : '')}>
      <div className="brand"><span className="brand-icon"><HeartHandshake size={24} /></span>careflow<span className="brand-dot">.</span>
        <button className="mobile-x" onClick={() => setMenu(false)} aria-label="Close menu"><X size={18} /></button>
      </div>
      <div className="agency"><span className="agency-logo">WC</span><span><strong>{data?.agency.name || 'Agency workspace'}</strong>
        <small>{data?.writable ? 'Private demo workspace' : 'Read-only sample'}</small></span></div>
      <nav aria-label="Main navigation">
        {visiblePages.map(item => <button key={item.key} className={'nav-item ' + (currentPage === item.key ? 'active' : '')}
          aria-current={currentPage === item.key ? 'page' : undefined} onClick={() => navigate(item.key)}>
          <item.icon size={18} />{item.label}{item.key === 'cases' && active.length > 0 && <b>{active.length}</b>}
        </button>)}
      </nav>
      <div className="side-space" />
      {!!data?.demoPersonas?.length && <label className="persona-picker">Preview demo role
        <select aria-label="Preview demo role" value={data.principal?.id || ''} disabled={busy}
          onChange={event => void switchPersona(event.target.value)}>
          {data.demoPersonas.map(item => <option key={item.id} value={item.id}>{roleNames[item.role]} · {item.name}</option>)}
        </select>
      </label>}
      <div className="side-profile"><span>{role === 'ADMIN' ? 'AD' : role === 'CAREGIVER' ? 'CG' : role === 'COORDINATOR' ? 'CO' : 'DV'}</span><div>
        <strong>{data?.principal?.name || 'Demo Viewer'}</strong><small>{role ? roleNames[role] : 'Fictional data'}</small>
      </div></div>
      {data?.principal && <button className="row-action sign-out" disabled={busy} onClick={() => void run(api.signOut, 'Signed out.')}>Sign out</button>}
    </aside>
    <div className="shell">
      <header className="topbar"><div>
        <button className="menu-trigger" aria-label="Open menu" onClick={() => setMenu(true)}><Menu size={21} /></button>
        <span>Workspace</span><ChevronRight size={14} /><strong>{visiblePages.find(item => item.key === currentPage)?.label}</strong>
      </div><div>
        <span className="demo-pill"><i />Demo environment</span>
        <button aria-label="Refresh data" onClick={() => void load()}><RefreshCw size={18} /></button>
      </div></header>
      <main>
        {error && !replyTo && <div className="alert" role="alert">{error}<button onClick={() => void load()}>Refresh</button></div>}
        {notice && <div className="notice" role="status"><CheckCircle2 size={17} />{notice}
          <button onClick={() => setNotice('')} aria-label="Dismiss"><X size={16} /></button></div>}
        {!data && !error && <div className="loading"><RefreshCw size={25} />Loading agency workspace…</div>}
        {data && <>
          {!data.writable && data.demoAvailable && <div className="demo-banner"><div>
            <strong>Try the shift recovery demo</strong><p>Start an isolated workspace with fictional caregivers and simulated messages.</p>
          </div><div className="demo-actions"><button className="row-action" onClick={() => setAccountOpen(show => !show)}>Use an invitation or sign in</button>
            <button className="primary" disabled={busy} onClick={() => void run(api.start, 'Private demo ready.')}>Start private demo</button></div></div>}
          {!data.principal && data.demoAvailable && (accountOpen || accountLink.has('invite') || accountLink.has('workspace')) &&
            <AccountForm invite={accountLink.get('invite') || ''} initialWorkspace={accountLink.get('workspace') || ''} busy={busy} run={run}
              onComplete={() => {
                window.history.replaceState(null, '', window.location.pathname);
                setAccountLink(new URLSearchParams());
                setAccountOpen(false);
              }} />}
          {currentPage === 'overview' && <>
            <div className="heading"><div><h1>Coverage overview</h1><p>Scheduled visits and recovery cases across your agency.</p></div>
              <button className="primary" onClick={() => navigate('schedule')}>View schedule <ArrowRight size={16} /></button></div>
            <div className="hero"><span className="hero-symbol"><Activity size={24} /></span><div>
              <h2>Shift recovery</h2><p>Find eligible caregivers, review replies and approve coverage.</p>
            </div><button onClick={() => navigate('cases')}>View recovery cases <ArrowRight size={16} /></button><div className="hero-deco" /></div>
            <div className="metrics">
              <Metric icon={<Inbox size={19} />} label="Open recovery cases" count={active.length} tone="violet" />
              <Metric icon={<Clock3 size={19} />} label="Awaiting approval" count={data.cases.filter(item => item.status === 'AWAITING_APPROVAL').length} tone="amber" />
              <Metric icon={<CheckCircle2 size={19} />} label="Shifts covered" count={data.cases.filter(item => item.status === 'ASSIGNED').length} tone="green" />
              <Metric icon={<Users size={19} />} label="Available caregivers" count={data.caregivers.filter(item => item.available).length} tone="blue" />
            </div>
            <div className="section-heading"><h2>Open cases</h2></div>
            <div className="case-cards">{active.slice(0, 3).map(item => <button className="case-card" key={item.id} onClick={() => viewCase(item.id)}>
              <div className="card-top"><strong>{shiftFor(item)?.clientName}</strong><Status value={item.status} /></div>
              <p><CalendarDays size={15} />{date(shiftFor(item)?.startAt || '')}</p>
              <p><Clock3 size={15} />Decision by {date(item.deadlineAt)}</p>
              <footer><span>{item.candidates.filter(candidate => candidate.eligible).length} eligible</span><span>Review case <ArrowRight size={15} /></span></footer>
            </button>)}</div>
            {active.length === 0 && <div className="empty">No open recovery cases.</div>}
          </>}
          {currentPage === 'cases' && <>
            <div className="heading compact"><h1>Recovery cases</h1></div>
            <div className="case-layout"><div className="case-list">
              <div className="search"><Search size={18} /><input aria-label="Search cases" placeholder="Search cases or clients"
                value={query} onChange={event => setQuery(event.target.value)} /></div>
              {data.cases.filter(item => (item.id + ' ' + shiftFor(item)?.clientName).toLowerCase().includes(query.toLowerCase()))
                .map(item => <button key={item.id} className={'case-row ' + (item.id === selected ? 'selected' : '')} onClick={() => setSelected(item.id)}>
                  <div><span>{item.id.slice(0, 8)}</span><Status value={item.status} /></div>
                  <strong>{shiftFor(item)?.clientName}</strong><small>{date(shiftFor(item)?.startAt || '')}</small>
                  <footer><Clock3 size={13} />Decision by {date(item.deadlineAt)}</footer>
                </button>)}
            </div><div className="case-detail">
              {openCase ? <Detail key={openCase.id} recovery={openCase} shift={shiftFor(openCase)} date={date}
                writable={coordinator} busy={busy} run={run} viewPolicy={viewPolicy} />
                : <div className="empty">No recovery cases. Cancel a scheduled shift to open one.</div>}
            </div></div>
          </>}
          {currentPage === 'schedule' && <>
            <div className="heading compact"><h1>{role === 'CAREGIVER' ? 'My shifts' : 'Shift schedule'}</h1></div>
            <div className="panel schedule-panel"><div className="panel-top"><h3>Scheduled visits</h3><span>{data.agency.timeZone}</span></div>
              <div className="table-wrap"><table><thead><tr><th>Client</th><th>Visit</th><th>Required skill</th><th>Caregiver</th><th>Status</th><th aria-label="Actions" /></tr></thead>
                <tbody>{data.shifts.map(shift => <tr key={shift.id}>
                  <td><strong>{shift.clientName}</strong></td><td>{date(shift.startAt)}<small>to {date(shift.endAt)}</small></td>
                  <td>{shift.requiredSkill}</td><td>{shift.caregiverName || 'Unassigned'}</td><td><Status value={shift.status} /></td>
                  <td>{coordinator && shift.status === 'SCHEDULED' && <button className="row-action" disabled={busy} onClick={() => void cancel(shift)}>Simulate cancel</button>}</td>
                </tr>)}</tbody></table></div>
            </div>
            {coordinator && <WorkspaceForm title="Add fictional shift" busy={busy} run={run} message="Shift added."
              submit={form => api.shift(field(form, 'client'), field(form, 'skill'), utc(field(form, 'start')), utc(field(form, 'end')))}>
              <label>Client name<input required name="client" maxLength={160} /></label>
              <label>Required skill<input required name="skill" maxLength={80} /></label>
              <label>Start (UTC)<input required name="start" type="datetime-local" /></label>
              <label>End (UTC)<input required name="end" type="datetime-local" /></label>
            </WorkspaceForm>}
          </>}
          {currentPage === 'team' && <>
            <div className="heading compact"><h1>Care team</h1></div>
            <div className="team-grid">{data.caregivers.map((item, index) => <div className="team-card" key={item.id}>
              <Avatar name={item.name} number={index} /><strong>{item.name}</strong><Status value={item.available ? 'ACTIVE' : 'UNAVAILABLE'} />
              <div>{item.skills.map(skill => <span key={skill}>{skill}</span>)}</div>
              {coordinator && <button className="row-action" disabled={busy}
                onClick={() => void run(() => api.availability(item.id, !item.available), 'Availability updated.')}>
                {item.available ? 'Mark unavailable' : 'Mark available'}</button>}
            </div>)}</div>
            {coordinator && <WorkspaceForm title="Add fictional caregiver" busy={busy} run={run} message="Caregiver added."
              submit={form => api.caregiver(field(form, 'name'), field(form, 'skills').split(',').map(value => value.trim()))}>
              <label>Caregiver name<input name="name" required maxLength={160} /></label>
              <label>Skills (comma separated)<input name="skills" required maxLength={500} /></label>
            </WorkspaceForm>}
          </>}
          {currentPage === 'knowledge' && <>
            <div className="heading compact"><h1>Agency knowledge</h1><p>Approved operating policies and their versions.</p></div>
            <div className="policy-list">{data.policies.map(policy => <div className="policy-card" key={policy.id}>
              <span><FileText size={23} /></span><div><strong>{policy.title} · v{policy.version}</strong>
                <details open={policyId === policy.id || undefined}><summary>Read document</summary><p className="policy-text">{policy.content}</p></details>
                {admin && policy.status === 'DRAFT' && <button className="row-action" disabled={busy}
                  onClick={() => void run(() => api.approvePolicy(policy.id), 'Policy activated.')}>Activate</button>}
                {admin && policy.status === 'ACTIVE' && <button className="row-action" disabled={busy}
                  onClick={() => void run(() => api.retirePolicy(policy.id), 'Policy retired.')}>Retire</button>}
              </div><Status value={policy.status} />
            </div>)}</div>
            {admin && <WorkspaceForm title="Import Markdown policy" busy={busy} run={run} message="Policy saved as a draft."
              submit={form => api.policy(field(form, 'title'), Number(field(form, 'version')), field(form, 'markdown'))}>
              <label>Title<input name="title" required maxLength={240} /></label>
              <label>Version<input type="number" name="version" required min={1} defaultValue={1} /></label>
              <label>Markdown content<textarea name="markdown" required maxLength={30000} /></label>
            </WorkspaceForm>}
          </>}
          {currentPage === 'access' && admin && <AccessPanel key={data.principal?.id} state={data} date={date} />}
          {currentPage === 'inbox' && role === 'CAREGIVER' && <>
            <div className="heading compact"><h1>My offers</h1><p>Review visits offered to you and send your response.</p></div>
            {data.inbox.length === 0 && <div className="empty">You have no delivered offers.</div>}
            <div className="offer-grid">{data.inbox.map(offer => <article className="panel access-panel" key={offer.id}>
              <div className="offer-heading"><h2>{offer.clientName}</h2><Status value={offer.status} /></div>
              <p>{offer.requiredSkill} · {date(offer.startAt)} to {date(offer.endAt)}</p>
              <p>Reply by {date(offer.deadlineAt)}</p>
              {offer.replyText && <p>{offer.replyText}</p>}
              {['DELIVERED', 'NEEDS_REVIEW'].includes(offer.status) && !['ASSIGNED', 'ESCALATED'].includes(offer.caseStatus) &&
                new Date(offer.deadlineAt).getTime() > Date.now() && <button className="primary" disabled={busy}
                  onClick={() => setReplyTo({ id: offer.id, caregiverName: data.principal!.name })}>Reply</button>}
            </article>)}</div>
          </>}
        </>}
      </main>
      <footer className="main-footer">CareFlow · Fictional portfolio demonstration</footer>
    </div>
    {menu && <button className="scrim" onClick={() => setMenu(false)} aria-label="Close navigation" />}
    {replyTo && <ReplyDialog key={replyTo.id} offer={replyTo} error={error} close={() => setReplyTo(undefined)} busy={busy} send={async (text, eventId) => {
      if (await run(() => api.respond(replyTo.id, text, eventId), 'Demo reply recorded.')) setReplyTo(undefined);
    }} />}
  </div>;
}

function Metric({ icon, label, count, tone }: { icon: React.ReactNode; label: string; count: number; tone: string }) {
  return <div className="metric"><span className={'metric-icon ' + tone}>{icon}</span><span>{label}</span><strong>{count}</strong></div>;
}

function WorkspaceForm({ title, children, submit, busy, run, message }: {
  title: string; children: React.ReactNode; submit: (data: FormData) => Promise<State>; busy: boolean; run: Action; message: string;
}) {
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = new FormData(form);
    if (await run(() => submit(values), message)) form.reset();
  }
  return <details className="panel workspace-form"><summary>{title}</summary><form onSubmit={save}>
    {children}<button className="primary" disabled={busy}>Save</button>
  </form></details>;
}

function Detail({ recovery, shift, date, writable, busy, run, viewPolicy }: {
  recovery: Case; shift?: Shift; date: (value: string) => string; writable: boolean; busy: boolean; run: Action;
  viewPolicy: (id: string) => void;
}) {
  const [briefing, setBriefing] = useState<Briefing>();
  const [briefingError, setBriefingError] = useState('');
  const [briefingBusy, setBriefingBusy] = useState(false);
  const actionOpen = writable && !['ASSIGNED', 'ESCALATED'].includes(recovery.status);
  const citations = briefing ? briefing.citations.filter(citation => recovery.citations.some(item =>
    item.documentId === citation.documentId && item.section === citation.section && item.excerpt === citation.excerpt)) : recovery.citations;
  async function generateBriefing() {
    setBriefingBusy(true);
    setBriefingError('');
    try { setBriefing(await api.brief(recovery.id)); }
    catch (error) { setBriefingError(error instanceof Error ? error.message : 'Briefing unavailable'); }
    finally { setBriefingBusy(false); }
  }
  return <>
    <div className="detail-head"><div><span className="eyebrow">Recovery case · {recovery.id.slice(0, 8)}</span>
      <h2>{shift?.clientName || 'Visit'}</h2><p><CalendarDays size={15} />{date(shift?.startAt || '')} · {shift?.requiredSkill}</p>
    </div><Status value={recovery.status} /></div>
    <div className="detail-content">
      <div className="deadline"><Clock3 size={19} /><div><strong>Decision deadline</strong><small>{date(recovery.deadlineAt)}</small></div></div>
      <section><div className="detail-section-title"><h3>Caregiver matches</h3><span>{recovery.candidates.filter(item => item.eligible).length} eligible</span></div>
        {recovery.candidates.map((candidate, index) => {
          const offer = recovery.offers.find(item => item.caregiverId === candidate.caregiverId);
          const actions = offer && writable && candidate.eligible ? caseActions(recovery, offer) : undefined;
          return <div className={'candidate ' + (candidate.eligible ? '' : 'ineligible')} key={candidate.caregiverId}>
            <Avatar name={candidate.name} number={index} /><div><strong>{candidate.name}</strong>
              <small>{candidate.reasons.join(' · ')}</small><span className="match-score">{candidate.eligible ? 'Match score ' + candidate.score : 'Ineligible'}</span>
              {offer && <Status value={offer.status} />}{offer?.replyText && <small>{offer.replyText}</small>}
            </div><div className="candidate-buttons">
              {actions?.approve && <button className="primary" disabled={busy}
                onClick={() => void run(() => api.approve(recovery.id, candidate.caregiverId), 'Replacement approved.')}>Approve</button>}
            </div>
          </div>;
        })}
        {actionOpen && recovery.status === 'OPEN' && <button className="primary outreach" disabled={busy}
          onClick={() => void run(() => api.outreach(recovery.id), 'Demo outreach queued.')}><MessageCircle size={17} />Start demo outreach</button>}
      </section>
      <section className="briefing">
        <div className="detail-section-title"><h3><Sparkles size={18} /> Coordinator briefing</h3></div>
        <p>{recovery.briefing}</p>
        {briefing && citations.length > 0 && <p>{briefing.text}</p>}
        {briefingError && <p role="alert">{briefingError}</p>}
        {citations.map(item => <PolicyCitation key={item.documentId + item.section + item.excerpt} item={item} viewPolicy={viewPolicy} />)}
        {writable && <button className="row-action" disabled={briefingBusy} onClick={() => void generateBriefing()}>
          {briefingBusy ? 'Retrieving…' : 'Generate briefing'}</button>}
      </section>
      {actionOpen && <section>
        <button className="row-action" disabled={busy} onClick={() => void run(() => api.escalate(recovery.id), 'Case escalated.')}>
          Escalate case</button>
        <WorkspaceForm title="Change decision deadline" busy={busy} run={run} message="Deadline updated."
          submit={form => api.deadline(recovery.id, utc(field(form, 'deadline')))}>
          <label>New deadline (UTC)<input required name="deadline" type="datetime-local" /></label>
        </WorkspaceForm>
      </section>}
      <section><div className="detail-section-title"><h3>Case activity</h3><span>{recovery.events.length} events</span></div>
        <div className="timeline">{[...recovery.events].reverse().map((event, index) => <div key={event.at + index}><i /><span>
          <strong>{event.type[0] + event.type.slice(1).toLowerCase().replaceAll('_', ' ')}</strong>
          <p>{event.detail}</p><small>{date(event.at)} · {event.actor}</small>
        </span></div>)}</div>
      </section>
    </div>
  </>;
}

function PolicyCitation({ item, viewPolicy }: { item: Citation; viewPolicy: (id: string) => void }) {
  return <details className="citation"><summary>{item.title} · v{item.version} · {item.section}</summary>
    <blockquote>{item.excerpt}</blockquote><button className="row-action" onClick={() => viewPolicy(item.documentId)}>Open policy version</button>
  </details>;
}

function ReplyDialog({ offer, error, close, busy, send }: {
  offer: Pick<Offer, 'id' | 'caregiverName'>; error: string; close: () => void; busy: boolean;
  send: (text: string, eventId: string) => Promise<void>;
}) {
  const [text, setText] = useState('');
  const submission = useRef<{ text: string; eventId: string }>(undefined);
  function submit(event: FormEvent) {
    event.preventDefault();
    const reply = text.trim();
    if (busy || !reply) return;
    if (submission.current?.text !== reply) submission.current = { text: reply, eventId: crypto.randomUUID() };
    void send(reply, submission.current.eventId);
  }
  return <dialog className="modal reply-dialog" ref={element => { if (element && !element.open) element.showModal(); }}
    aria-labelledby="reply-title" onCancel={close}>
    <button className="modal-close" type="button" aria-label="Close" onClick={close}><X size={19} /></button>
    <span className="modal-icon"><MessageCircle size={22} /></span><h2 id="reply-title">Simulate caregiver reply</h2>
    <p>Reply as {offer.caregiverName}. No message will leave the demo.</p>
    <form onSubmit={submit}>
      <label htmlFor="reply-text">Reply text</label><textarea id="reply-text" maxLength={1000} required value={text}
        onChange={event => setText(event.target.value)} placeholder="Yes, I can cover this shift." />
      {error && <div className="alert" role="alert">{error}</div>}
      <div className="modal-buttons"><button type="button" onClick={close}>Cancel</button>
        <button className="primary" disabled={!text.trim() || busy}>Send demo reply</button></div>
    </form>
  </dialog>;
}
