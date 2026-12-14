export type Caregiver = { id: string; name: string; skills: string[]; available: boolean };
export type Shift = { id: string; clientName: string; startAt: string; endAt: string; requiredSkill: string; status: string; caregiverName?: string };
export type Candidate = { caregiverId: string; name: string; score: number; eligible: boolean; reasons: string[] };
export type Offer = { id: string; caregiverId: string; caregiverName: string; status: string; replyText?: string; interpretation?: string };
export type Citation = { documentId: string; title: string; version: string; section: string; excerpt: string };
export type Briefing = { text: string; citations: Citation[]; reviewRequired: boolean };
export type Case = {
  id: string; shiftId: string; status: string; deadlineAt: string; candidates: Candidate[]; offers: Offer[];
  briefing: string; citations: Citation[]; assignedCaregiverId?: string;
  events: { at: string; type: string; detail: string; actor: string; correlationId: string }[];
};
export type Policy = { id: string; title: string; version: number; content: string; status: string };
export type State = {
  agency: { id: string; name: string; timeZone: string }; csrfToken: string | null; writable: boolean;
  demoAvailable: boolean; caregivers: Caregiver[]; shifts: Shift[]; cases: Case[]; policies: Policy[];
};

let csrfToken: string | undefined;

async function request<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const response = await fetch('/api/v1' + path, {
    method,
    credentials: 'same-origin',
    headers: {
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(method !== 'GET' && csrfToken && { 'X-CSRF-TOKEN': csrfToken }),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new Error(problem?.detail || problem?.message || 'Request failed (' + response.status + ')');
  }
  return response.json() as Promise<T>;
}

async function workspace(path: string, method = 'GET', body?: unknown): Promise<State> {
  const state = await request<State>(path, method, body);
  csrfToken = state.csrfToken ?? undefined;
  return state;
}

export const api = {
  load: () => workspace('/demo/state'),
  start: () => workspace('/demo/start', 'POST'),
  cancel: (id: string) => workspace('/shifts/' + id + '/cancel', 'POST'),
  outreach: (id: string) => workspace('/cases/' + id + '/outreach', 'POST'),
  respond: (id: string, text: string) =>
    workspace('/offers/' + id + '/respond', 'POST', { text, eventId: crypto.randomUUID() }),
  approve: (id: string, caregiverId: string) =>
    workspace('/cases/' + id + '/approve', 'POST', { caregiverId }),
  escalate: (id: string) => workspace('/cases/' + id + '/escalate', 'POST'),
  deadline: (id: string, deadlineAt: string) => workspace('/cases/' + id + '/deadline', 'POST', { deadlineAt }),
  brief: (id: string) => request<Briefing>('/cases/' + id + '/briefing', 'POST'),
  caregiver: (name: string, skills: string[]) => workspace('/caregivers', 'POST', { name, skills, available: true }),
  availability: (id: string, available: boolean) =>
    workspace('/caregivers/' + id + '/availability', 'POST', { available }),
  shift: (clientName: string, requiredSkill: string, startAt: string, endAt: string) =>
    workspace('/shifts', 'POST', { clientName, requiredSkill, startAt, endAt }),
  policy: (title: string, version: number, markdown: string) =>
    workspace('/policies', 'POST', { title, version, markdown }),
  approvePolicy: (id: string) => workspace('/policies/' + id + '/approve', 'POST'),
  retirePolicy: (id: string) => workspace('/policies/' + id + '/retire', 'POST'),
};
