import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Account, AccountBody, AccountTransfer, Calculation, CreditBody, CreditCurve, CreditView, Horizon, LedgerEntry, LedgerEntryBody, LedgerView, SavingsChart, SalaryChange, SalaryChangeBody, SalaryChangeView, Employer, EmployerView, Group, Item, ItemBody, Municipality, Scenario,
  ScenarioBody, ScenarioDetail, ShareTarget, ShareTargetBody, Target, TargetBody, TaxStatus, TaxPreview, TaxPreviewBody, PersonalSettings, Task, TaskOverview, EstvLocation, WealthView, DeductionBody, EmployerBody,
} from './models';

/**
 * The headers of a request. `background`: the page asks by itself (a timer), not the user, so the SSO service must not
 * count it as use of the session (X-Background); otherwise an open page would keep the login alive.
 */
function by(background: boolean): { headers: Record<string, string> } {
  return { headers: background ? { 'X-Background': '1' } : {} };
}

/** One place for every backend call. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  // scenarios
  scenarios(): Observable<Scenario[]> { return this.http.get<Scenario[]>('/api/scenarios'); }
  scenario(id: number, background = false): Observable<ScenarioDetail> {
    return this.http.get<ScenarioDetail>(`/api/scenarios/${id}`, by(background));
  }
  createScenario(name: string, copyFromId: number, settings: ScenarioBody, savingsHidden: boolean | null): Observable<{ id: number }> {
    return this.http.post<{ id: number }>('/api/scenarios', { name, copyFromId, settings, savingsHidden });
  }
  updateScenario(id: number, body: ScenarioBody): Observable<Scenario> {
    return this.http.put<Scenario>(`/api/scenarios/${id}`, body);
  }
  deleteScenario(id: number): Observable<void> { return this.http.delete<void>(`/api/scenarios/${id}`); }
  saveTargets(id: number, targets: TargetBody[]): Observable<Target[]> {
    return this.http.put<Target[]>(`/api/scenarios/${id}/savings-targets`, targets);
  }
  calculation(id: number, background = false): Observable<Calculation> {
    return this.http.get<Calculation>(`/api/scenarios/${id}/calculation`, by(background));
  }
  /** While the tax table is missing: the tax and everything calculated from it are null, the split is empty. */
  calculationWithoutTax(id: number, background = false): Observable<Calculation> {
    return this.http.get<Calculation>(`/api/scenarios/${id}/calculation/without-tax`, by(background));
  }

  // groups and items
  addGroup(scenarioId: number, name: string): Observable<Group> {
    return this.http.post<Group>(`/api/scenarios/${scenarioId}/groups`, { name });
  }
  updateGroup(id: number, name: string, active: boolean, hidden?: boolean): Observable<Group> {
    return this.http.put<Group>(`/api/groups/${id}`, { name, active, hidden });
  }
  deleteGroup(id: number): Observable<void> { return this.http.delete<void>(`/api/groups/${id}`); }
  addItem(groupId: number, body: ItemBody): Observable<Item> { return this.http.post<Item>(`/api/groups/${groupId}/items`, body); }
  updateItem(id: number, body: ItemBody): Observable<Item> { return this.http.put<Item>(`/api/items/${id}`, body); }
  deleteItem(id: number): Observable<void> { return this.http.delete<void>(`/api/items/${id}`); }
  /** Sets (body) or removes (null) the target share of a group or a position. */
  saveShareTarget(owner: 'groups' | 'items', id: number, body: ShareTargetBody | null): Observable<unknown> {
    return body === null
      ? this.http.delete<void>(`/api/${owner}/${id}/target`)
      : this.http.put<ShareTarget>(`/api/${owner}/${id}/target`, body);
  }

  // order: all ids of the list, in their new order
  orderGroups(scenarioId: number, ids: number[]): Observable<void> {
    return this.http.put<void>(`/api/scenarios/${scenarioId}/groups/order`, ids);
  }
  orderItems(groupId: number, ids: number[]): Observable<void> {
    return this.http.put<void>(`/api/groups/${groupId}/items/order`, ids);
  }
  orderTargets(scenarioId: number, ids: number[]): Observable<void> {
    return this.http.put<void>(`/api/scenarios/${scenarioId}/savings-targets/order`, ids);
  }

  // accounts, credits, transfers
  accounts(): Observable<Account[]> { return this.http.get<Account[]>('/api/accounts'); }
  addAccount(body: AccountBody): Observable<Account> { return this.http.post<Account>('/api/accounts', body); }
  updateAccount(id: number, body: AccountBody): Observable<Account> { return this.http.put<Account>(`/api/accounts/${id}`, body); }
  orderAccounts(ids: number[]): Observable<void> { return this.http.put<void>('/api/accounts/order', ids); }
  deleteAccount(id: number): Observable<void> { return this.http.delete<void>(`/api/accounts/${id}`); }
  credits(): Observable<CreditView[]> { return this.http.get<CreditView[]>('/api/credits'); }
  addCredit(body: CreditBody): Observable<CreditView> { return this.http.post<CreditView>('/api/credits', body); }
  updateCredit(id: number, body: CreditBody): Observable<CreditView> { return this.http.put<CreditView>(`/api/credits/${id}`, body); }
  deleteCredit(id: number): Observable<void> { return this.http.delete<void>(`/api/credits/${id}`); }
  setCreditPaidOff(id: number, paidOff: boolean): Observable<CreditView> {
    return this.http.put<CreditView>(`/api/credits/${id}/paid-off`, { paidOff });
  }
  addCreditToScenario(scenarioId: number, creditId: number): Observable<void> {
    return this.http.post<void>(`/api/scenarios/${scenarioId}/credits`, { creditId });
  }
  switchCredit(scenarioId: number, creditId: number, active: boolean): Observable<void> {
    return this.http.put<void>(`/api/scenarios/${scenarioId}/credits/${creditId}`, { active });
  }
  removeCreditFromScenario(scenarioId: number, creditId: number): Observable<void> {
    return this.http.delete<void>(`/api/scenarios/${scenarioId}/credits/${creditId}`);
  }
  transfers(scenarioId: number): Observable<AccountTransfer[]> {
    return this.http.get<AccountTransfer[]>(`/api/scenarios/${scenarioId}/transfers`);
  }

  creditCurve(id: number): Observable<CreditCurve> { return this.http.get<CreditCurve>(`/api/credits/${id}/curve`); }

  // savings ledger and chart
  ledger(): Observable<LedgerView> { return this.http.get<LedgerView>('/api/ledger'); }
  openLedger(balances: Record<string, number>): Observable<LedgerView> {
    return this.http.post<LedgerView>('/api/ledger/opening', { balances });
  }
  addLedgerEntry(body: LedgerEntryBody): Observable<LedgerEntry> { return this.http.post<LedgerEntry>('/api/ledger/entries', body); }
  deleteLedgerEntry(id: number): Observable<void> { return this.http.delete<void>(`/api/ledger/entries/${id}`); }
  setEmergencyBalance(balance: number): Observable<LedgerView> {
    return this.http.put<LedgerView>('/api/ledger/emergency-balance', { balance });
  }
  /** Sets one fund to a new balance: the difference is booked as a deposit or a withdrawal. */
  setFundBalance(fund: string, balance: number): Observable<LedgerView> {
    return this.http.put<LedgerView>('/api/ledger/balance', { fund, balance });
  }
  /** With `until` ("2031-03") the projection runs to the end of that month (at most 50 years) and the horizon is ignored. */
  savingsChart(scenarioId: number, horizon: Horizon, until?: string): Observable<SavingsChart> {
    let params = new HttpParams().set('horizon', horizon);
    if (until) { params = params.set('until', until); }
    return this.http.get<SavingsChart>(`/api/scenarios/${scenarioId}/savings-chart`, { params });
  }

  // salary-change log (separate from the budget)
  salaryChanges(): Observable<SalaryChangeView[]> { return this.http.get<SalaryChangeView[]>('/api/salary-changes'); }
  addSalaryChange(body: SalaryChangeBody): Observable<SalaryChange> { return this.http.post<SalaryChange>('/api/salary-changes', body); }
  updateSalaryChange(id: number, body: SalaryChangeBody): Observable<SalaryChange> {
    return this.http.put<SalaryChange>(`/api/salary-changes/${id}`, body);
  }
  deleteSalaryChange(id: number): Observable<void> { return this.http.delete<void>(`/api/salary-changes/${id}`); }

  // employers, municipalities, tax
  employers(): Observable<EmployerView[]> { return this.http.get<EmployerView[]>('/api/employers'); }
  addEmployer(body: EmployerBody): Observable<EmployerView> { return this.http.post<EmployerView>('/api/employers', body); }
  updateEmployer(id: number, body: EmployerBody): Observable<EmployerView> {
    return this.http.put<EmployerView>(`/api/employers/${id}`, body);
  }
  deleteEmployer(id: number): Observable<void> { return this.http.delete<void>(`/api/employers/${id}`); }
  saveDeduction(employerId: number, body: DeductionBody): Observable<EmployerView> {
    return this.http.post<EmployerView>(`/api/employers/${employerId}/deductions`, body);
  }
  deleteDeduction(employerId: number, id: number): Observable<EmployerView> {
    return this.http.delete<EmployerView>(`/api/employers/${employerId}/deductions/${id}`);
  }
  municipalities(): Observable<Municipality[]> { return this.http.get<Municipality[]>('/api/municipalities'); }
  addMunicipality(name: string, canton: string | null, estvId: string | null = null): Observable<Municipality> {
    return this.http.post<Municipality>('/api/municipalities', { name, canton, estvId });
  }
  searchMunicipalities(q: string, year: number | null): Observable<EstvLocation[]> {
    let params = new HttpParams().set('q', q);
    if (year !== null) { params = params.set('year', year); }
    return this.http.get<EstvLocation[]>('/api/municipalities/search', { params });
  }
  taxStatus(scenarioId: number, background = false): Observable<TaxStatus> {
    return this.http.get<TaxStatus>(`/api/scenarios/${scenarioId}/tax-status`, by(background));
  }
  previewTaxTable(scenarioId: number, body: TaxPreviewBody, background = false): Observable<TaxPreview> {
    return this.http.post<TaxPreview>(`/api/scenarios/${scenarioId}/tax-table/preview`, body, by(background));
  }
  previewTaxStatus(scenarioId: number, body: TaxPreviewBody, background = false): Observable<TaxStatus> {
    return this.http.post<TaxStatus>(`/api/scenarios/${scenarioId}/tax-status/preview`, body, by(background));
  }
  retryTaxFetch(scenarioId: number): Observable<void> {
    return this.http.post<void>(`/api/scenarios/${scenarioId}/tax-status/retry`, {});
  }

  // tasks
  tasks(): Observable<TaskOverview> { return this.http.get<TaskOverview>('/api/tasks'); }
  completeTask(id: number): Observable<Task> { return this.http.post<Task>(`/api/tasks/${id}/done`, {}); }
  reopenTask(id: number): Observable<Task> { return this.http.post<Task>(`/api/tasks/${id}/reopen`, {}); }

  // personal settings and wealth of a tax year
  personalSettings(): Observable<PersonalSettings> { return this.http.get<PersonalSettings>('/api/settings'); }
  savePersonalSettings(birthday: string | null): Observable<PersonalSettings> {
    return this.http.put<PersonalSettings>('/api/settings', { birthday });
  }
  wealth(taxYear: number): Observable<WealthView> { return this.http.get<WealthView>(`/api/wealth/${taxYear}`); }
}

/**
 * Values for the message of an error code, e.g. the chain of FORMULA_CIRCLE. A list (the formulas that block a
 * delete) becomes one text.
 */
export function errorParams(err: unknown): Record<string, string> {
  const params = err instanceof HttpErrorResponse ? err.error?.params : undefined;
  if (!params || typeof params !== 'object') { return {}; }
  const out: Record<string, string> = {};
  for (const [k, v] of Object.entries(params as Record<string, unknown>)) {
    out[k] = Array.isArray(v) ? v.join('; ') : String(v);
  }
  return out;
}

/** The backend sends a short code in "detail" (e.g. NO_TAX_TABLE). */
export function errorCode(err: unknown): string {
  if (err instanceof HttpErrorResponse) {
    const detail = err.error?.detail;
    if (typeof detail === 'string' && detail.length > 0) { return detail; }
    return 'HTTP_' + err.status;
  }
  return 'UNKNOWN';
}
