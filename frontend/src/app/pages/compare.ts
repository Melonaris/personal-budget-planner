import { Component, computed, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorCode } from '../core/api.service';
import { ChfPipe } from '../core/chf.pipe';
import { TabContext } from '../core/tab-context';
import { CalcResult, Scenario, ShareCheck } from '../core/models';

/** savings: how the savings target stands (null without one). */
interface Column { scenario: Scenario; result: CalcResult | null; savings: ShareCheck | null; error: string | null }
interface Metric { key: string; get: (r: CalcResult) => number | null; strong?: boolean; sign?: -1 | 1 }

/** Side-by-side comparison of scenarios (each with its own salary, tax profile and costs). */
@Component({
  selector: 'app-compare',
  imports: [TranslatePipe, ChfPipe],
  template: `
    <h1>{{ 'compare.title' | translate }}</h1>
    <section class="card stack">
      <p class="muted small">{{ 'compare.help' | translate }}</p>
      <div class="row picks" role="group" [attr.aria-label]="'compare.pick' | translate">
        @for (s of scenarios(); track s.id) {
          <label class="switch">
            <input type="checkbox" [checked]="selected().includes(s.id)" (change)="toggle(s.id)" />{{ s.name }}
          </label>
        }
      </div>
    </section>

    @if (columns().length === 0) {
      <p class="muted">{{ 'compare.none' | translate }}</p>
    } @else {
      <div class="card scroll">
        <table class="grid">
          <thead>
            <tr>
              <th scope="col">{{ 'compare.metric' | translate }}</th>
              @for (c of columns(); track c.scenario.id) { <th scope="col">{{ c.scenario.name }}</th> }
              @if (columns().length === 2) { <th scope="col">{{ 'compare.difference' | translate }}</th> }
            </tr>
          </thead>
          <tbody>
            @for (m of metrics; track m.key) {
              <tr [class.strong]="m.strong">
                <th scope="row">{{ 'compare.' + m.key | translate }}</th>
                @for (c of columns(); track c.scenario.id) {
                  <td>{{ c.result ? (value(m, c) | chf) : '–' }}</td>
                }
                @if (columns().length === 2) {
                  <td [class.pos]="delta(m) > 0" [class.neg]="delta(m) < 0">{{ deltaText(m) }}</td>
                }
              </tr>
            }
            @for (t of targetNames(); track t) {
              <tr>
                <th scope="row">{{ t }}</th>
                @for (c of columns(); track c.scenario.id) { <td>{{ c.result ? (c.result.allocations[t] | chf) : '–' }}</td> }
                @if (columns().length === 2) { <td>{{ allocDelta(t) }}</td> }
              </tr>
            }
            <tr>
              <th scope="row">{{ 'compare.savingsShare' | translate }}</th>
              <!-- red when the budget misses its savings target -->
              @for (c of columns(); track c.scenario.id) { <td [class.neg]="c.savings?.status === 'MISSED'">{{ c.result && c.result.surplusPercent !== null ? c.result.surplusPercent + ' %' : '–' }}</td> }
              @if (columns().length === 2) { <td></td> }
            </tr>
          </tbody>
        </table>
        @for (c of columns(); track c.scenario.id) {
          @if (c.error) { <p class="banner warn small">{{ c.scenario.name }}: {{ 'error.' + c.error | translate }}</p> }
        }
      </div>
    }
  `,
  styles: `
    .scroll { overflow-x: auto; padding: 0; }
    .strong th, .strong td { font-weight: 700; }
    .pos { color: var(--ok); } .neg { color: var(--danger); }
    .picks { gap: 1rem; }
  `,
})
export class ComparePage {
  private readonly api = inject(ApiService);

  protected readonly scenarios = signal<Scenario[]>([]);
  protected readonly selected = signal<number[]>([]);
  protected readonly columns = signal<Column[]>([]);

  protected readonly metrics: Metric[] = [
    { key: 'gross', get: (r) => r.grossMonthly },
    { key: 'net', get: (r) => r.net },
    { key: 'tax', get: (r) => r.taxMonthly, sign: -1 },
    { key: 'disposable', get: (r) => r.disposable, strong: true },
    { key: 'costs', get: (r) => r.costsTotal, sign: -1 },
    { key: 'surplus', get: (r) => r.surplus, strong: true },
    { key: 'pillar3a', get: (r) => r.pillar3aMonthly },
    { key: 'essential', get: (r) => r.essentialMonthly },
    { key: 'emergencyTarget', get: (r) => r.emergencyTarget },
  ];

  protected readonly targetNames = computed(() => {
    const names = new Set<string>();
    this.columns().forEach((c) => Object.keys(c.result?.allocations ?? {}).forEach((n) => names.add(n)));
    return [...names];
  });

  constructor() {
    inject(TabContext).onStale(() => this.init(this.selected()));
    void this.init();
  }

  /** keep: the budgets that were picked before the data was loaded again. */
  private async init(keep?: number[]): Promise<void> {
    const list = await firstValueFrom(this.api.scenarios());
    this.scenarios.set(list);
    const base = list.find((s) => s.isBase);
    const other = list.find((s) => !s.isBase);
    this.selected.set(keep?.filter((id) => list.some((s) => s.id === id)) ?? [base?.id, other?.id].filter((x): x is number => x !== undefined));
    await this.reload();
  }

  protected async toggle(id: number): Promise<void> {
    this.selected.update((ids) => (ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id]));
    await this.reload();
  }

  private async reload(): Promise<void> {
    const chosen = this.scenarios().filter((s) => this.selected().includes(s.id));
    this.columns.set(await Promise.all(chosen.map(async (scenario): Promise<Column> => {
      try {
        const calc = await firstValueFrom(this.api.calculation(scenario.id));
        return { scenario, result: calc.result, savings: calc.savingsTarget, error: null };
      } catch (e) {
        return { scenario, result: null, savings: null, error: errorCode(e) };
      }
    })));
  }

  protected value(m: Metric, c: Column): number | null {
    const v = c.result ? m.get(c.result) : null;
    return v === null ? null : v * (m.sign ?? 1);
  }

  protected delta(m: Metric): number {
    const [a, b] = this.columns();
    const va = a && this.value(m, a);
    const vb = b && this.value(m, b);
    return va === null || vb === null || va === undefined || vb === undefined ? 0 : vb - va;
  }

  protected deltaText(m: Metric): string {
    const d = this.delta(m);
    return d === 0 ? '' : (d > 0 ? '+' : '−') + new Intl.NumberFormat('de-CH', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Math.abs(d));
  }

  protected allocDelta(name: string): string {
    const [a, b] = this.columns();
    const d = (b?.result?.allocations[name] ?? 0) - (a?.result?.allocations[name] ?? 0);
    return Math.abs(d) < 0.005 ? '' : (d > 0 ? '+' : '−') + new Intl.NumberFormat('de-CH', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Math.abs(d));
  }
}
