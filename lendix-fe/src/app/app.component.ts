import { CommonModule } from "@angular/common";
import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  signal,
} from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { DomSanitizer, SafeResourceUrl } from "@angular/platform-browser";
import Swal from "sweetalert2";
import { FormBuilder, ReactiveFormsModule, Validators } from "@angular/forms";
import { finalize, switchMap } from "rxjs";
import { GroupLoansComponent } from "./group-loans.component";

const LENDIX_ALERT = Swal.mixin({
  background: "#fbfcfb",
  color: "#123744",
  buttonsStyling: false,
  customClass: {
    popup: "lendix-alert",
    title: "lendix-alert-title",
    htmlContainer: "lendix-alert-text",
    confirmButton: "lendix-alert-confirm",
    cancelButton: "lendix-alert-cancel",
    denyButton: "lendix-alert-deny",
  },
});

@Component({
  selector: "app-root",
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, GroupLoansComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` <div *ngIf="authLoading()" class="app-loading-screen" role="status" aria-live="polite"><div class="loading-mark">L</div><strong>Comprobando sesión…</strong><span>Preparando tu panel</span></div><ng-container *ngIf="!loggedIn(); else shell"
      ><main class="login-page">
        <section class="login-brand">
          <div class="brand"><b>L</b><strong>Lendix</strong></div>
          <div class="login-copy">
            <small>CONTROL FINANCIERO INTELIGENTE</small>
            <h1>Tu cartera,<br /><span>bajo control.</span></h1>
            <p>
              Una forma más clara de administrar préstamos, pagos y clientes.
            </p>
          </div>
          <footer>✓ PEN &nbsp; ✓ Seguro &nbsp; ✓ America/Lima</footer>
        </section>
        <section class="login-box">
          <div class="mobile-brand brand"><b>L</b><strong>Lendix</strong></div>
          <small>BIENVENIDO DE VUELTA</small>
          <h2>Accede a tu panel</h2>
          <p>Ingresa tus credenciales de administrador.</p>
          <form [formGroup]="loginForm" (ngSubmit)="login()" autocomplete="on">
            <label
              >Usuario<input
                formControlName="username"
                autocomplete="username"
                name="username"
                placeholder="admin" /></label
            ><label
              >Contraseña
              <div class="password-field">
                <input
                  [type]="showPassword() ? 'text' : 'password'"
                  formControlName="password"
                  autocomplete="current-password"
                  name="password"
                  placeholder="••••••••"
                /><button
                  type="button"
                  class="eye-button"
                  (click)="showPassword.set(!showPassword())"
                  [attr.aria-label]="
                    showPassword() ? 'Ocultar contraseña' : 'Mostrar contraseña'
                  "
                >
                  {{ showPassword() ? "◉" : "◌" }}
                </button>
              </div></label
            >
            <div class="error" *ngIf="loginError()">{{ loginError() }}</div>
            <button class="primary wide" [class.is-loading]="loginLoading()" [disabled]="loginForm.invalid || loginLoading()">
              {{ loginLoading() ? "Iniciando sesión…" : "Entrar al panel" }} <span>{{ loginLoading() ? "◌" : "→" }}</span>
            </button>
          </form>
          <small class="hint"
            >Acceso privado para el administrador de Lendix</small
          >
        </section>
      </main></ng-container
    >
    <ng-template #shell
      ><main class="app-shell">
        <aside [class.mobile-open]="sidebarOpen()">
          <div class="brand"><b>L</b><strong>Lendix</strong></div>
          <div class="workspace">
            <i></i
            ><span
              ><small>ESPACIO DE TRABAJO</small
              ><strong>Mi cartera</strong></span
            >⌄
          </div>
          <nav>
            <small>GESTIÓN</small
            ><a
              [class.active]="section() === 'dashboard'"
              (click)="navigate('dashboard')"
              >⌂ &nbsp;Resumen</a
            ><a
              [class.active]="section() === 'customers'"
              (click)="navigate('customers')"
              >♙ &nbsp;Clientes</a
            ><a
              [class.active]="section() === 'group-loans'"
              (click)="navigate('group-loans')"
              >◉ &nbsp;Préstamos grupales</a
            ><a
              [class.active]="section() === 'loans'"
              (click)="navigate('loans')"
              >◈ &nbsp;Préstamos</a
            ><a
              [class.active]="section() === 'owner-loans'"
              (click)="navigate('owner-loans')"
              >♢ &nbsp;Préstamos propietarios</a
            ><a
              [class.active]="section() === 'history'"
              (click)="navigate('history')"
              >▤ &nbsp;Historial</a
            ><a
              [class.active]="section() === 'payments'"
              (click)="navigate('payments')"
              >↗ &nbsp;Pagos</a
            ><a
              [class.active]="section() == 'capital'"
              (click)="navigate('capital')"
              >◉ &nbsp;Capital</a
            ><a
              [class.active]="section() === 'expenses'"
              (click)="navigate('expenses')"
              >▣ &nbsp;Gastos</a
            ><a
              [class.active]="section() === 'cash-closing'"
              (click)="navigate('cash-closing')"
              >◫ &nbsp;Cierre de caja</a
            ><a
              [class.active]="section() === 'bank-loan'"
              (click)="navigate('bank-loan'); loadBankLoan()"
              >▣ &nbsp;Préstamo bancario</a
            >
          </nav>
          <div class="profile">
            <b>A</b
            ><span
              ><strong>Administrador</strong
              ><small>Cuenta principal</small></span
            ><button (click)="logout()">↪</button>
          </div>
        </aside>
        <section class="main">
          <header>
            <button class="sidebar-toggle" type="button" aria-label="Abrir menú" (click)="sidebarOpen.set(!sidebarOpen())">☰</button>
            <div class="mobile-brand brand">
              <b>L</b><strong>Lendix</strong>
            </div>
            <div class="top-right">
              <span>11 de noviembre, 2026</span
              ><button
                class="header-icon"
                data-tooltip="Buscar"
                aria-label="Buscar"
                (click)="search()"
              >
                ⌕</button
              ><button
                class="header-icon"
                data-tooltip="Pagos que vencen mañana"
                aria-label="Pagos que vencen mañana"
                (click)="showNotifications()"
              >
                ♧</button
              ><button class="user" (click)="accountMenu.set(!accountMenu())">
                <b>A</b> Admin⌄
              </button>
              <div class="account-menu" *ngIf="accountMenu()">
                <strong>Administrador</strong><small>Sesión activa</small
                ><button (click)="logout()">↪ Cerrar sesión</button>
              </div>
            </div>
          </header>
          <div class="content" [ngSwitch]="section()">
            <app-group-loans *ngSwitchCase="'group-loans'"></app-group-loans>
            <ng-container *ngSwitchCase="'dashboard'"
              ><div *ngIf="dashboardLoading()" class="dashboard-skeleton" role="status" aria-label="Cargando resumen"><div class="skeleton-heading"></div><div class="skeleton-stat-grid"><i *ngFor="let item of [1,2,3,4,5,6]"></i></div><div class="skeleton-columns"><i></i><i></i></div></div><div class="heading">
                <div>
                  <small>RESUMEN DE CARTERA</small>
                  <h1>Buenos días, Admin <span>👋</span></h1>
                  <p>Este es el estado de tu operación hoy.</p>
                </div>
                <div class="heading-actions"><button class="primary" (click)="section.set('loans')">＋ Nuevo préstamo</button><button class="secondary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/portfolio.pdf', 'Estado de la cartera')">Vista previa</button></div>
              </div>
              <div class="stats">
                <article>
                  <i>◉</i
                  ><span
                    >Capital total<strong>{{ capital() }}</strong
                    ><em>Capital general configurado</em></span
                  >
                </article>
                <article>
                  <i class="purple">◒</i
                  ><span
                    >Capital prestado<strong>{{ placed() }}</strong
                    ><em>Desembolsado en préstamos</em></span
                  >
                </article>
                <article>
                  <i class="orange">♙</i
                  ><span
                    >Total cobrado<strong>{{ collected() }}</strong
                    ><em>Pagos recibidos</em></span
                  >
                </article>
                <article>
                  <i class="red">!</i
                  ><span
                    >Saldo contable<strong>{{ bankBalance() }}</strong
                    ><em>Calculado con movimientos registrados</em></span
                  >
                </article>
                <article>
                  <i class="profit-icon">↗</i
                  ><span
                    >Ganancia acumulada<strong>{{ profit() }}</strong
                    ><em>Intereses cobrados hasta hoy</em></span
                  >
                </article>
                <article>
                  <i class="purple">∑</i
                  ><span
                    >Intereses proyectados<strong>{{ projectedProfit() }}</strong
                    ><em>Estimación total de la cartera activa</em></span
                  >
                </article>
                <article>
                  <i>▣</i
                  ><span
                    >Cartera pendiente<strong>{{ outstanding() }}</strong
                    ><em>Capital aún por recuperar</em></span
                  >
                </article>
                <article>
                  <i class="orange">↗</i
                  ><span
                    >Cobrado este mes<strong>{{ collectedThisMonth() }}</strong
                    ><em>{{ recoveryRate() }}% de recuperación</em></span
                  >
                </article>
              </div>
              <div class="columns">
                <section class="panel chart">
                  <div><h2>Flujo real de caja</h2><p>Entradas y salidas registradas en los últimos 6 meses</p></div>
                  <div class="cash-flow-table" *ngIf="cashFlow().length; else noCashFlow">
                    <div class="cash-flow-head"><span>Mes</span><span>Entradas</span><span>Salidas</span><span>Neto</span></div>
                    <div class="cash-flow-row" *ngFor="let item of cashFlow()"><span>{{ item.period }}</span><span>{{ money(item.inflows) }}</span><span>{{ money(item.outflows) }}</span><strong [class.negative-value]="item.net < 0">{{ money(item.net) }}</strong></div>
                  </div>
                  <ng-template #noCashFlow><p class="empty-state">No hay movimientos registrados para este período.</p></ng-template>
                </section>
                <section class="panel actions">
                  <h2>Acciones rápidas</h2>
                  <p>Lo que necesitas hacer hoy</p>
                  <button (click)="section.set('customers')">
                    <i>♙</i
                    ><span
                      ><strong>Nuevo cliente</strong
                      ><small>Registra una persona</small></span
                    >→</button
                  ><button (click)="section.set('loans')">
                    <i class="purple">◈</i
                    ><span
                      ><strong>Crear préstamo</strong
                      ><small>Desembolsa capital</small></span
                    >→</button
                  ><button (click)="section.set('payments'); showPayment.set(true)">
                    <i class="orange">↗</i
                    ><span
                      ><strong>Registrar pago</strong
                      ><small>Actualiza una cuota</small></span
                    >→
                  </button>
                </section>
              </div>
              <section class="panel collection-summary"><h2>Cobranza real</h2><p>{{ paymentCount() }} pagos registrados · {{ principalCollected() }} de capital recuperado · {{ interestCollected() }} de intereses cobrados.</p><p>Saldo pendiente: <strong>{{ outstanding() }}</strong> · Vence hoy: <strong>{{ dueToday() }}</strong> · Vence mañana: <strong>{{ dueTomorrow() }}</strong> · Último cálculo: <strong>{{ calculatedAt() }}</strong></p></section></ng-container
            >
            <section *ngSwitchCase="'customers'" class="module">
              <div class="heading">
                <div>
                  <small>GESTIÓN</small>
                  <h1>Clientes</h1>
                  <p>Administra la información de tus clientes.</p>
                </div>
                <div class="heading-actions"><button class="primary" (click)="showCustomer.set(!showCustomer())">＋ Nuevo cliente</button><button class="secondary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/customers.pdf', 'Directorio de clientes')">Vista previa</button></div>
              </div>
              <section class="panel">
                <div *ngIf="showCustomer()" class="form-modal-backdrop" (click)="showCustomer.set(false); cancelCustomerEdit()">
                  <section class="form-modal-card customer-form-modal" (click)="$event.stopPropagation()">
                    <div class="form-modal-head"><div><small>GESTIÓN</small><h2>{{ editingCustomer() ? 'Editar cliente' : 'Nuevo cliente' }}</h2><p>Registra los datos principales del cliente.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showCustomer.set(false); cancelCustomerEdit()">×</button></div>
                    <form
                      [formGroup]="customerForm"
                      (ngSubmit)="createCustomer()"
                      class="form-grid customer-form"
                    >
                  <label
                    >Nombre completo<input
                      formControlName="fullName"
                      placeholder="Ej. María García" /></label
                  ><label
                    >DNI<input
                      formControlName="dni"
                      placeholder="8 dígitos" /></label
                  ><label
                    >Teléfono<input
                      formControlName="phone"
                      placeholder="999 999 999" /></label
                  ><label
                    >Correo<input
                      formControlName="email"
                      placeholder="opcional" /></label
                  ><label
                    >Distrito<select formControlName="district"><option value="">Selecciona distrito</option><option *ngFor="let district of caneteDistricts" [value]="district">{{ district }}</option></select></label
                  ><label
                    >Calle / avenida<input
                      formControlName="street"
                      placeholder="Ej. Santo Solano" /></label
                  ><label
                    >Mz. / lote<input
                      formControlName="lot"
                      placeholder="Opcional" /></label
                  ><label
                    >N.º de vivienda<input
                      formControlName="houseNumber"
                      placeholder="Ej. 350" /></label
                  ><label
                    >Referencia de ubicación<input
                      formControlName="addressReference"
                      placeholder="Ej. frente al parque" /></label
                  ><label class="check-field"
                    >Teléfono principal<input type="checkbox" formControlName="phoneIsYape" /> También es Yape</label
                  ><label class="check-field"
                    ><span>&nbsp;</span><input type="checkbox" formControlName="phoneIsPlin" /> También es Plin</label
                  ><label
                    >Otro celular (opcional)<input
                      formControlName="alternatePhone"
                      placeholder="9 dígitos" /></label
                  ><label
                    >Billetera del otro celular<select formControlName="alternateWallet"><option value="">Sin otro número</option><option value="YAPE">Yape</option><option value="PLIN">Plin</option><option value="BIM">BIM</option></select></label
                  ><label
                    >Banco (opcional)<select formControlName="bankName"><option value="">Sin cuenta bancaria</option><option *ngFor="let bank of banks" [value]="bank">{{ bank }}</option></select></label
                  ><label
                    >Tipo de cuenta<select formControlName="accountType"><option value="">Sin especificar</option><option value="AHORROS">Ahorros</option><option value="CORRIENTE">Corriente</option></select></label
                  ><label
                    >Número de cuenta<input
                      formControlName="accountNumber"
                      placeholder="Número de cuenta" /></label
                  ><label
                    >CCI<input
                      formControlName="cci"
                      placeholder="Código interbancario" /></label
                  ><button
                    class="primary is-loading"
                    [disabled]="customerForm.invalid || savingCustomer()"
                  >
                    {{
                      savingCustomer()
                        ? "Guardando..."
                        : editingCustomer()
                          ? "Actualizar"
                          : "Guardar"
                    }}</button
                  ><button
                    type="button"
                    class="secondary"
                    *ngIf="editingCustomer()"
                    (click)="cancelCustomerEdit()"
                  >
                    Cancelar
                  </button>
                    </form>
                  </section>
                </div>
                <div class="customer-toolbar">
                  <div class="customer-toolbar-title"><h2>{{ customerFilterLabel() }}</h2><span *ngIf="customerFilter() === 'active'">Vista principal</span></div>
                  <div class="filter-chips" role="group" aria-label="Otras vistas"><button *ngIf="customerFilter() !== 'active'" type="button" (click)="setCustomerFilter('active')">Activos</button><button type="button" [class.active]="customerFilter() === 'inactive'" (click)="setCustomerFilter('inactive')">Inactivos</button><button type="button" [class.active]="customerFilter() === 'all'" (click)="setCustomerFilter('all')">Todos</button></div>
                </div>
                <p>{{ filteredCustomers().length }} registros encontrados</p>
                <div class="table customer-table">
                  <div class="row head">
                    <span>Cliente</span><span>DNI</span><span>Teléfono</span
                    ><span>Score crediticio</span><span>Acciones</span>
                  </div>
                  <div class="row" *ngFor="let c of filteredCustomers()">
                    <span
                      ><b class="mini">{{ c.full_name?.charAt(0) }}</b
                      >{{ c.full_name }}</span
                    ><span>{{ c.dni }}</span
                    ><span>{{ c.phone }}</span
                    ><span
                      class="status score-badge"
                      [class.score-low]="customerRiskClass(c) === 'score-low'"
                      [class.score-medium]="
                        customerRiskClass(c) === 'score-medium'
                      "
                      [class.score-high]="customerRiskClass(c) === 'score-high'"
                      ><i class="score-dot"></i>{{ customerScore(c) }}</span
                    ><span class="customer-actions"
                      ><button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Editar cliente"
                        aria-label="Editar cliente"
                        (click)="editCustomer(c)"
                      >
                        ✎</button
                      ><button
                        type="button"
                        class="icon-action customer-report"
                        data-tooltip="Reporte del cliente como imagen"
                        aria-label="Reporte del cliente como imagen"
                        (click)="customerReportImage(c)"
                      >
                        ▧</button
                      ><a
                        class="icon-action customer-report"
                        data-tooltip="Reporte del cliente en PDF"
                        aria-label="Reporte del cliente en PDF"
                        (click)="openPdfPreview('/api/v1/reports/customers/' + c.id + '.pdf', 'Reporte crediticio · ' + c.full_name)"
                        >▤</a
                      ><button
                        type="button"
                        *ngIf="c.active"
                        data-tooltip="Eliminar cliente"
                        aria-label="Eliminar cliente"
                        (click)="removeCustomer(c.id)"
                      >
                        ⌫</button
                      ><button
                        type="button"
                        class="restore"
                        *ngIf="!c.active"
                        data-tooltip="Restaurar cliente"
                        aria-label="Restaurar cliente"
                        (click)="restoreCustomer(c.id)"
                      >
                        ↻
                      </button></span
                    >
                  </div>
                  <p *ngIf="!filteredCustomers().length">
                    No hay clientes en este filtro.
                  </p>
                </div>
              </section>
            </section>
            <section *ngSwitchCase="'loans'" class="module">
              <div class="heading">
                <div>
                  <small>GESTIÓN</small>
                  <h1>Préstamos</h1>
                  <p>Controla tu cartera y el estado de cada operación.</p>
                </div>
                <div class="heading-actions"><button class="primary" (click)="showLoan.set(!showLoan())">＋ Nuevo préstamo</button><button class="secondary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/portfolio.pdf', 'Estado de la cartera')">Vista previa</button></div>
              </div>
              <section class="panel">
                <div *ngIf="showLoan()" class="form-modal-backdrop" (click)="showLoan.set(false)">
                  <section class="form-modal-card loan-form-modal" (click)="$event.stopPropagation()">
                    <div class="form-modal-head"><div><small>GESTIÓN</small><h2>Nuevo préstamo</h2><p>Configura capital, tasa y calendario de pago.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showLoan.set(false)">×</button></div>
                    <form
                      [formGroup]="loanForm"
                      (ngSubmit)="createLoan()"
                      class="form-grid"
                    >
                  <label
                    >Cliente<select formControlName="customerId">
                      <option value="">Selecciona cliente</option>
                      <option
                        *ngFor="let c of activeCustomers()"
                        [value]="c.id"
                      >
                        {{ c.full_name }} — {{ c.dni }}
                      </option>
                    </select></label
                  ><label
                    >Capital solicitado
                    <div class="money-field">
                      <span>S/</span
                    ><input
                        type="number"
                        formControlName="principal"
                        placeholder="0.00"
                        (input)="requestLoanSimulation()"
                      /></div></label
                  ><label
                    >Tasa<select formControlName="interestRate" (change)="requestLoanSimulation()">
                      <option [value]="10">10%</option>
                      <option [value]="15">15%</option>
                      <option [value]="20">20%</option>
                      <option [value]="25">25%</option>
                      <option [value]="30">30%</option>
                      <option [value]="40">40%</option>
                      <option [value]="50">50%</option>
                    </select></label
                  ><label
                    >Aplicación de tasa<select formControlName="ratePeriod" (change)="requestLoanSimulation()">
                      <option value="MONTHLY">Por período</option>
                      <option value="TOTAL">Total del préstamo (una vez)</option>
                    </select></label
                  ><label
                    >Cuotas<select formControlName="termCount" (change)="requestLoanSimulation()">
                      <option [value]="1">1</option>
                      <option [value]="2">2</option>
                      <option [value]="3">3</option>
                      <option [value]="4">4</option>
                      <option [value]="6">6</option>
                      <option [value]="8">8</option>
                      <option [value]="10">10</option>
                      <option [value]="12">12</option>
                    </select></label
                  ><label
                    >Frecuencia<select
                      formControlName="paymentFrequency"
                      (change)="syncFirstDueDate(); requestLoanSimulation()"
                    >
                      <option value="MONTHLY">Mensual</option>
                      <option value="WEEKLY">Semanal</option>
                      <option value="DAILY">Diaria</option>
                    </select></label
                  ><label
                    >Fecha de desembolso<input
                      type="date"
                      formControlName="disbursementDate"
                      (change)="syncFirstDueDate(); requestLoanSimulation()" /></label
                  ><label
                    >Primera fecha<input
                      type="date"
                      formControlName="firstDueDate"
                      (change)="requestLoanSimulation()" /></label
                  ><div class="loan-simulation" *ngIf="loanSimulation() as simulation">
                    <div class="loan-simulation-head"><div><strong>Simulación del préstamo</strong><small>{{ loanSimulationLoading() ? 'Calculando con el backend…' : 'Calculada por el backend.' }}</small></div><span>{{ money(simulation.totalDue) }}</span></div>
                    <div class="loan-simulation-metrics"><div><small>Total de intereses</small><b>{{ money(simulation.totalInterest) }}</b></div><div><small>Cuota estimada</small><b>{{ money(simulation.installmentAmount) }}</b></div><div><small>Primer vencimiento</small><b>{{ simulation.firstDueDate }}</b></div></div>
                    <div class="loan-simulation-schedule"><div class="loan-simulation-schedule-title">Cronograma estimado · {{ simulation.installments.length }} cuotas</div><div class="loan-simulation-row" *ngFor="let installment of simulation.installments"><span>Cuota {{ installment.number }}</span><span>{{ installment.dueDate }}</span><strong>{{ money(installment.amount) }}</strong></div></div>
                  </div>
                  ><button
                    class="primary"
                    [class.is-loading]="savingLoan()"
                    [disabled]="loanForm.invalid || savingLoan()"
                  >
                    {{ savingLoan() ? "Guardando..." : "Crear préstamo" }}
                  </button>
                  <div class="error" *ngIf="loanError()">{{ loanError() }}</div>
                    </form>
                  </section>
                </div>
                <section
                  class="loan-detail modal-backdrop"
                  *ngIf="selectedLoan() && !loanDetailLoading()"
                >
                  <div class="detail-head">
                    <div>
                      <small>DETALLE DEL PRESTAMO</small>
                      <h2>{{ selectedLoan().full_name }}</h2>
                      <p>
                        {{
                          money(selectedLoan().outstanding_principal)
                        }}
                        pendientes - {{ installments().length }} cuotas ·
                        {{ frequencyLabel(selectedLoan().payment_frequency) }}
                      </p>
                    </div>
                    <div class="detail-actions">
                      <button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Editar préstamo"
                        aria-label="Editar préstamo"
                        (click)="editLoan()"
                      >
                        ✎</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Aumentar capital"
                        aria-label="Aumentar capital"
                        (click)="increasePrincipal()"
                      >
                        ＋</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Descargar cronograma PDF"
                        aria-label="Descargar cronograma PDF"
                        (click)="openPdfPreview('/api/v1/loans/' + selectedLoan().id + '/schedule.pdf', 'Cronograma · ' + selectedLoan().full_name)"
                      >
                        ▤</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Descargar cronograma como imagen"
                        aria-label="Descargar cronograma como imagen"
                        (click)="downloadScheduleImage()"
                      >
                        ▧</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        data-tooltip="Vista previa del reporte"
                        aria-label="Vista previa del reporte"
                        (click)="openPdfPreview('/api/v1/loans/' + selectedLoan().id + '/report.pdf', 'Reporte del préstamo · ' + selectedLoan().full_name)"
                      >
                        ▦</button
                      ><button
                        type="button"
                        class="icon-action danger-button"
                        data-tooltip="Liquidar préstamo"
                        aria-label="Liquidar préstamo"
                        (click)="previewLiquidation()"
                      >
                        ✓</button
                      ><button
                        type="button"
                        class="icon-action cancel-button"
                        data-tooltip="Cancelar préstamo"
                        aria-label="Cancelar préstamo"
                        (click)="cancelLoan()"
                      >
                        ⌫
                      </button>
                    </div>
                    <button
                      type="button"
                      class="icon-action close-action"
                      data-tooltip="Cerrar detalle"
                      aria-label="Cerrar detalle"
                      (click)="closeLoanDetail()"
                    >
                      ✕
                    </button>
                  </div>
                  <div class="table">
                    <div class="row head">
                      <span>#</span><span>Vencimiento</span><span>Importe</span
                      ><span>Estado</span><span>Acciones</span>
                    </div>
                    <div
                      class="row installment-row"
                      *ngFor="let i of installments()"
                    >
                      <span class="installment-number">{{
                        i.installment_number
                      }}</span
                      ><span>{{ i.due_date }}</span
                      ><span>{{ money(i.amount_due) }}</span
                      ><span
                        ><span
                          class="status"
                          [class.partial-status]="i.status === 'PARTIAL'"
                          >{{
                            i.status === "PAID"
                              ? "PAGADO"
                              : i.status === "PARTIAL"
                                ? "PARCIAL · pendiente " +
                                  money(i.amount_due - (i.amount_paid || 0))
                                : "PENDIENTE"
                          }}</span
                        ></span
                      ><span class="row-actions"
                        ><button
                          type="button"
                          class="status pay-action icon-action"
                          data-tooltip="Registrar abono o adelanto"
                          aria-label="Registrar abono o adelanto"
                          *ngIf="i.status !== 'PAID'"
                          (click)="payInstallment(i)"
                        >
                          Abonar cuota</button
                        ><button
                          type="button"
                          class="status pay-action icon-action"
                          data-tooltip="Ver o descargar voucher"
                          aria-label="Ver o descargar voucher"
                          *ngIf="i.status === 'PAID'"
                          (click)="reprintPayment(i)"
                        >
                          ▧
                        </button></span
                      >
                    </div>
                  </div>
                </section>
                <div *ngIf="loanDetailLoading()" class="loan-detail-loading modal-backdrop" role="status" aria-label="Cargando detalle del préstamo">
                  <div class="detail-skeleton-card"><div class="skeleton-line skeleton-kicker"></div><div class="skeleton-line skeleton-title"></div><div class="skeleton-line skeleton-subtitle"></div><div class="detail-skeleton-table"><i *ngFor="let row of [1,2,3,4,5,6]"></i></div></div>
                </div>
                <h2>Cartera de préstamos</h2>
                <p>{{ loans().length }} préstamos activos</p>
                <div class="table loan-table">
                  <div class="row head" style="grid-template-columns:minmax(210px,1.7fr) minmax(95px,.9fr) minmax(95px,.9fr) minmax(170px,1.35fr) minmax(55px,.55fr)">
                    <span>Cliente</span><span>Capital</span><span>Saldo</span
                    ><span>Próximo pago</span><span>Cuota</span>
                  </div>
                  <div
                    class="row loan-row"
                    style="grid-template-columns:minmax(210px,1.7fr) minmax(95px,.9fr) minmax(95px,.9fr) minmax(170px,1.35fr) minmax(55px,.55fr)"
                    *ngFor="let l of loans()"
                    (click)="openLoan(l)"
                  >
                    <span>{{ l.full_name }}</span
                    ><span>{{ money(l.principal) }}</span
                    ><span>{{ money(l.outstanding_principal) }}</span
                    ><span>{{ l.next_due_date ? (l.next_due_date + " · " + money(l.next_payment_amount)) : "Sin cuotas" }}</span
                    ><span>{{ l.next_installment_number ? ("#" + l.next_installment_number) : "—" }}</span>
                  </div>
                  <p *ngIf="!loans().length">
                    Aún no hay préstamos registrados.
                  </p>
                </div>
              </section>
            </section>
            <section *ngSwitchCase="'owner-loans'" class="module">
              <div class="heading"><div><small>SOLO PROPIETARIOS</small><h1>Préstamos sin intereses</h1><p>Victor y Marcos Eduardo aparecen aquí aunque no tengan préstamos activos.</p></div><button class="primary" (click)="showOwnerLoan.set(true)">＋ Nuevo préstamo</button></div>
              <section class="panel owner-loans-panel"><div *ngIf="showOwnerLoan()" class="form-modal-backdrop" (click)="showOwnerLoan.set(false)"><section class="form-modal-card" (click)="$event.stopPropagation()"><div class="form-modal-head"><div><small>SOLO PROPIETARIOS</small><h2>Registrar préstamo del propietario</h2><p>Este registro es solo para controlar una deuda interna sin intereses.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showOwnerLoan.set(false)">×</button></div><form [formGroup]="ownerLoanForm" (ngSubmit)="createOwnerLoan()" class="form-grid"><label>Propietario<select formControlName="customerId"><option value="">Selecciona propietario</option><option *ngFor="let c of ownerCustomers()" [value]="c.id">{{c.full_name}}</option></select></label><label>Monto<input type="number" min="1" formControlName="principal"></label><label>Fecha del registro<input type="date" formControlName="firstDueDate"></label><button class="primary" [disabled]="ownerLoanForm.invalid || savingOwnerLoan()">{{ savingOwnerLoan() ? 'Guardando...' : 'Registrar deuda interna' }}</button></form></section></div><h2>Propietarios</h2><p>Solo Victor Torreblanca y Marcos Eduardo Torreblanca Franco · interés 0%</p><div class="table"><div class="row head"><span>Propietario</span><span>Capital</span><span>Saldo</span><span>Estado</span></div><div class="row" *ngFor="let l of ownerRows()"><span>{{l.full_name}}</span><span>{{money(l.principal)}}</span><span>{{money(l.outstanding_principal)}}</span><span class="status">{{ l.status === 'SIN PRÉSTAMO' ? 'SIN PRÉSTAMO' : ('0% · ' + l.status) }}</span></div></div></section>
            </section>
            <section *ngSwitchCase="'capital'" class="module">
              <div class="heading">
                <div>
                  <small>CONTROL DE CAPITAL</small>
                  <h1>Aportes de capital</h1>
                  <p>Capital general de S/ 10,000 con aportes separados de Victor y Marcos.</p>
                </div>
                <div class="heading-actions"><button class="primary" (click)="showCapital.set(!showCapital())">＋ Nuevo aporte</button><button class="secondary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/capital.pdf', 'Reporte de capital')">Vista previa</button></div>
              </div>
              <section class="capital-summary">
                <article>
                  <small>GENERAL</small
                  ><strong>{{ money(capitalTotal("GENERAL")) }}</strong>
                </article>
                <article>
                  <small>VICTOR</small
                  ><strong>{{ money(capitalTotal("VICTOR")) }}</strong>
                </article>
                <article>
                  <small>MARCOS</small
                  ><strong>{{ money(capitalTotal("MARCOS")) }}</strong>
                </article>
              </section>
              <section class="panel">
                <div *ngIf="showCapital()" class="form-modal-backdrop" (click)="showCapital.set(false)">
                  <section class="form-modal-card" (click)="$event.stopPropagation()">
                    <div class="form-modal-head"><div><small>CONTROL DE CAPITAL</small><h2>Nuevo aporte</h2><p>Registra un movimiento de capital.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showCapital.set(false)">×</button></div>
                    <form
                      [formGroup]="capitalForm"
                      (ngSubmit)="createCapitalContribution()"
                      class="form-grid"
                    >
                  <label
                    >Tipo de dinero<select formControlName="contributor">
                      <option value="GENERAL">Dinero general</option>
                      <option value="VICTOR">Aporte de Victor</option>
                      <option value="MARCOS">Aporte de Marcos</option>
                    </select></label
                  ><label
                    >Monto aportado
                    <div class="money-field">
                      <span>S/</span
                      ><input
                        type="number"
                        min="1"
                        step="1"
                        formControlName="amount"
                        placeholder="0"
                      /></div></label
                  ><label
                    >Fecha<input
                      type="date"
                      formControlName="contributionDate" /></label
                  ><label
                    >Nota<input
                      formControlName="notes"
                      placeholder="Ej. aporte inicial" /></label
                  ><button
                    class="primary"
                    [disabled]="capitalForm.invalid || savingCapital()"
                  >
                    {{ savingCapital() ? "Guardando..." : "Guardar aporte" }}
                  </button>
                    </form>
                  </section>
                </div>
                <h2>Movimientos de capital</h2>
                <p>{{ capitalContributions().length }} aportes registrados</p>
                <div class="table capital-table">
                  <div class="row head">
                    <span>Tipo</span><span>Aportado</span><span>Devuelto</span
                    ><span>Pendiente</span><span>Acciones</span>
                  </div>
                  <div class="row" *ngFor="let item of capitalContributions()">
                    <span>{{ contributorLabel(item.contributor) }}</span
                    ><span>{{ money(item.amount) }}</span
                    ><span>{{ money(item.returned_amount) }}</span
                    ><span
                      class="status"
                      [class.paid-status]="!item.pending_amount"
                      >{{ money(item.pending_amount) }}</span
                    ><span
                      ><button
                        type="button"
                        class="status pay-action"
                        *ngIf="item.pending_amount"
                        (click)="registerCapitalReturn(item)"
                      >
                        Registrar devolución
                      </button></span
                    >
                  </div>
                  <p *ngIf="!capitalContributions().length">
                    Aún no hay aportes registrados.
                  </p>
                </div>
              </section>
            </section>
            <section *ngSwitchCase="'expenses'" class="module">
              <div class="heading"><div><small>CONTROL DE CAJA</small><h1>Gastos del negocio</h1><p>Registra copias, movilidad y cualquier salida real de caja.</p></div><button class="primary" (click)="showExpense.set(true)">＋ Nuevo gasto</button></div>
              <section class="panel">
                <div *ngIf="showExpense()" class="form-modal-backdrop" (click)="showExpense.set(false)"><section class="form-modal-card" (click)="$event.stopPropagation()"><div class="form-modal-head"><div><small>SALIDA DE CAJA</small><h2>Registrar gasto</h2><p>El monto se descontará del saldo contable.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showExpense.set(false)">×</button></div><form [formGroup]="expenseForm" (ngSubmit)="createExpense()" class="form-grid"><label>Título<input formControlName="title" placeholder="Ej. Copias de contratos"></label><label>Monto<div class="money-field"><span>S/</span><input type="number" min="0.01" step="0.01" formControlName="amount" placeholder="0.00"></div></label><label>Descripción<textarea formControlName="description" placeholder="Qué se pagó y para qué"></textarea></label><label>Fecha<input type="date" formControlName="expenseDate"></label><button class="primary" [disabled]="expenseForm.invalid || savingExpense()">{{ savingExpense() ? 'Guardando...' : 'Registrar gasto' }}</button></form></section></div>
                <h2>Gastos registrados</h2><p>{{ expenses().length }} salidas registradas · Total: <strong>{{ money(totalExpenses()) }}</strong></p>
                <div class="table"><div class="row head"><span>Título</span><span>Descripción</span><span>Monto</span><span>Fecha</span></div><div class="row" *ngFor="let item of expenses()"><span>{{ item.title }}</span><span>{{ item.description || '—' }}</span><span>{{ money(item.amount) }}</span><span>{{ item.expense_date }}</span></div><p *ngIf="!expenses().length">Aún no hay gastos registrados.</p></div>
              </section>
            </section>
            <section *ngSwitchCase="'cash-closing'" class="module">
              <div class="heading"><div><small>CONTROL DIARIO</small><h1>Cierre de caja</h1><p>Compara lo que debería haber en caja con el dinero real contado.</p></div></div>
              <section class="panel cash-closing-panel">
                <div class="cash-closing-date"><label>Fecha del cierre<input type="date" [value]="cashClosingDate()" (change)="cashClosingDate.set($any($event.target).value); loadCashClosing()"></label><button class="secondary" type="button" (click)="loadCashClosing()">↻ Actualizar</button></div>
                <div *ngIf="cashClosing() as closing" class="cash-closing-summary"><div><small>Saldo inicial</small><strong>{{ money(closing.openingBalance) }}</strong></div><div><small>Entradas</small><strong class="positive-value">{{ money(closing.inflows) }}</strong></div><div><small>Salidas</small><strong>{{ money(closing.outflows) }}</strong></div><div><small>Saldo esperado</small><strong>{{ money(closing.expectedBalance) }}</strong></div></div>
                <form [formGroup]="cashClosingForm" (ngSubmit)="saveCashClosing()" class="cash-closing-form"><label>Saldo real contado<div class="money-field"><span>S/</span><input type="number" min="0" step="0.01" formControlName="actualBalance" placeholder="0.00"></div></label><label>Observación<textarea formControlName="notes" placeholder="Ej. faltaron S/ 10 por movilidad"></textarea></label><button class="primary" [disabled]="cashClosingForm.invalid || savingCashClosing()">{{ savingCashClosing() ? 'Guardando...' : 'Cerrar caja del día' }}</button></form>
                <div *ngIf="cashClosing()?.actualBalance !== null && cashClosing()?.actualBalance !== undefined" class="cash-closing-result" [class.cash-closing-difference]="cashClosing()?.difference !== 0"><strong>Diferencia registrada: {{ money(cashClosing()?.difference || 0) }}</strong><span>{{ cashClosing()?.difference === 0 ? 'La caja coincide.' : 'Revisa esta diferencia antes de continuar.' }}</span></div>
              </section>
            </section>
            <section *ngSwitchCase="'bank-loan'" class="module bank-loan-module">
              <div class="heading bank-loan-page-heading">
                <div><small>OBLIGACIONES FINANCIERAS</small><h1>Préstamos bancarios</h1><p>Organiza cada deuda por separado y controla cuánto has pagado y cuánto falta.</p></div>
                <div class="heading-actions"><button class="primary" type="button" (click)="openBankLoanCreate()">＋ Añadir préstamo</button><button class="secondary report-button" type="button" (click)="loadBankLoan()">↻ Actualizar</button></div>
              </div>
              <section class="bank-loan-kpis">
                <article class="bank-kpi-card"><span class="bank-kpi-icon green">↗</span><div><small>CAPITAL RECIBIDO</small><strong>{{ money(bankLoanSummary().total_borrowed || 0) }}</strong><p>Dinero que te entregaron</p></div></article>
                <article class="bank-kpi-card"><span class="bank-kpi-icon purple">Σ</span><div><small>TOTAL A DEVOLVER</small><strong>{{ money(bankLoanSummary().total_to_repay || 0) }}</strong><p>Capital más cuotas</p></div></article>
                <article class="bank-kpi-card"><span class="bank-kpi-icon orange">%</span><div><small>INTERÉS ESTIMADO</small><strong>{{ money(bankLoanSummary().estimated_interest || 0) }}</strong><p>Costo total de tus préstamos</p></div></article>
                <article class="bank-kpi-card"><span class="bank-kpi-icon blue">✓</span><div><small>YA PAGADO</small><strong>{{ money(bankLoanSummary().total_paid || 0) }}</strong><p>Cuotas registradas</p></div></article>
                <article class="bank-kpi-card bank-kpi-card-wide"><span class="bank-kpi-icon red">!</span><div><small>SALDO PENDIENTE</small><strong>{{ money(bankLoanSummary().total_pending || 0) }}</strong><p>{{ bankLoanSummary().active_loans || 0 }} préstamos activos</p></div></article>
              </section>
              <div *ngIf="showBankLoan()" class="form-modal-backdrop" (click)="showBankLoan.set(false); bankLoanEditingId.set(null)"><section class="form-modal-card bank-loan-form-modal" (click)="$event.stopPropagation()"><div class="form-modal-head"><div><small>{{ bankLoanEditingId() ? 'EDITAR OBLIGACIÓN' : 'NUEVA OBLIGACIÓN' }}</small><h2>{{ bankLoanEditingId() ? 'Actualizar préstamo bancario' : 'Registrar préstamo bancario' }}</h2><p>{{ bankLoanEditingId() ? 'Corrige los datos sin perder las cuotas ya pagadas.' : 'Usa los datos de tu contrato. Podrás marcar las cuotas pagadas después.' }}</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showBankLoan.set(false); bankLoanEditingId.set(null)">×</button></div><form [formGroup]="bankLoanForm" (ngSubmit)="saveBankLoan()" class="form-grid"><label>Banco o entidad<input formControlName="lenderName" placeholder="BCP, Interbank, financiera..."><small>Quién te otorgó el préstamo</small></label><label>Dinero recibido<input type="number" min="1" step="0.01" formControlName="principal" placeholder="Ej. 13,000"><small>Monto que ingresó a tu cuenta</small></label><label>Número de cuotas<input type="number" min="1" max="360" formControlName="installmentCount" placeholder="Ej. 24"><small>Plazo total del préstamo</small></label><label>Monto de cada cuota<input type="number" min="0.01" step="0.01" formControlName="installmentAmount" placeholder="Ej. 952"><small>Pago fijo mensual</small></label><label *ngIf="!bankLoanEditingId()">Cuotas ya pagadas<input type="number" min="0" [max]="bankLoanForm.get('installmentCount')?.value || 360" formControlName="paidInstallments" placeholder="Ej. 2"><small>Avance actual al registrarlo</small></label><label>Fecha de inicio<input type="date" formControlName="startDate"><small>Cuándo recibiste el dinero</small></label><label>Primer vencimiento<input type="date" formControlName="firstDueDate"><small>Fecha exacta de la primera cuota; las demás serán mensuales</small></label><button class="primary" [disabled]="bankLoanForm.invalid || savingBankLoan()">{{ savingBankLoan() ? 'Guardando...' : (bankLoanEditingId() ? 'Guardar cambios' : 'Guardar préstamo') }}</button></form></section></div>
              <section class="panel bank-loan-list-panel bank-loan-overview"><div class="bank-loan-section-head"><div><div class="section-kicker">MIS OBLIGACIONES</div><h2>Préstamos registrados</h2><p>{{ bankLoans().length }} {{ bankLoans().length === 1 ? 'préstamo' : 'préstamos' }} · haz clic en uno para ver sus cuotas.</p></div><span class="section-help">{{ bankLoans().length ? 'Toca una fila para abrir' : 'Aún no tienes préstamos' }}</span></div><div class="table bank-loans-list"><div class="row head"><span>Banco o entidad</span><span>Monto recibido</span><span>Cuota</span><span>Avance</span><span>Estado</span></div><div class="row bank-loan-select-row" *ngFor="let loan of bankLoans()" [class.selected]="bankLoan()?.id === loan.id" (click)="selectBankLoan(loan); showBankLoanDetail.set(true)"><span><b>{{ loan.lender_name }}</b><small>Inicio {{ loan.start_date }}</small></span><span>{{ money(loan.principal) }}</span><span>{{ money(loan.installment_amount) }}</span><span><b>{{ loan.paid_count || 0 }}/{{ loan.installment_count }}</b><i class="loan-progress"><em [style.width.%]="bankLoanProgressPercent(loan)"></em></i><small>{{ bankLoanProgressPercent(loan) }}% completado</small></span><span class="status">{{ loan.status === 'PAID' ? 'LIQUIDADO' : 'ACTIVO' }}</span></div><p *ngIf="!bankLoans().length" class="empty-state">Aún no hay obligaciones registradas. Usa “Añadir préstamo” para comenzar.</p></div></section>
              <div *ngIf="showBankLoanDetail() && bankLoan()" class="bank-loan-detail-backdrop" (click)="showBankLoanDetail.set(false)"><section class="bank-loan-detail-modal" *ngIf="bankLoan() as loan" (click)="$event.stopPropagation()"><div class="bank-loan-modal-head"><div><div class="section-kicker">DETALLE DEL PRÉSTAMO</div><h2>{{ loan.lender_name }}</h2><p>Inicio {{ loan.start_date }} · {{ loan.installment_count }} cuotas de {{ money(loan.installment_amount) }}</p></div><div class="bank-loan-modal-head-actions"><span class="status">{{ loan.status === 'PAID' ? 'LIQUIDADO' : 'ACTIVO' }}</span><button type="button" class="secondary bank-loan-edit-button" (click)="openBankLoanEdit(loan)">Editar préstamo</button><button type="button" class="secondary bank-loan-edit-button" (click)="openBankLoanScheduleEditor()">Editar todo el calendario</button><button type="button" class="modal-close" aria-label="Cerrar detalle" (click)="showBankLoanDetail.set(false)">×</button></div></div><div *ngIf="bankLoanScheduleEditing()" class="bank-loan-schedule-editor"><div><strong>Reprogramar todas las cuotas</strong><small>Elige el primer vencimiento; las demás fechas se calcularán mensualmente.</small></div><input type="date" [value]="bankLoanScheduleDate()" (change)="bankLoanScheduleDate.set($any($event.target).value)"><button type="button" class="primary" (click)="applyBankLoanSchedule()">Guardar todas las fechas</button></div><div class="bank-loan-summary"><div><span>Dinero recibido</span><strong>{{ money(loan.principal) }}</strong></div><div><span>Total pagado</span><strong class="positive-value">{{ money(bankLoanPaid()) }}</strong></div><div><span>Saldo por pagar</span><strong>{{ money(bankLoanPending()) }}</strong></div><div><span>Próxima cuota</span><strong>{{ bankLoanNextInstallment() ? ('#' + bankLoanNextInstallment()) : '—' }}</strong></div></div><div class="bank-loan-heading"><div><h2>Cronograma de pagos</h2><p>Marca una cuota pagada para actualizar el saldo bancario.</p></div><span class="schedule-count">{{ bankLoanPaidCount() }}/{{ bankLoanInstallments().length }} pagadas</span></div><div class="table bank-loan-table"><div class="row head"><span>Cuota</span><span>Vencimiento</span><span>Importe</span><span>Estado</span><span>Acción</span></div><div class="row" *ngFor="let i of bankLoanInstallments()"><span><b>Cuota {{ i.installment_number }}</b></span><span>{{ i.due_date }}</span><span>{{ money(i.amount_due) }}</span><span class="status" [class.paid-status]="i.status === 'PAID'">{{ i.status === 'PAID' ? 'PAGADA' : 'PENDIENTE' }}</span><span><button *ngIf="i.status !== 'PAID'" type="button" class="status pay-action" (click)="payBankLoanInstallment(i)">Marcar pagada</button><small *ngIf="i.status === 'PAID'">Pagada {{ i.paid_at }}</small></span></div><p *ngIf="!bankLoanInstallments().length" class="empty-state">No hay cuotas configuradas.</p></div></section></div>
              <section *ngIf="!bankLoan() && !bankLoans().length" class="panel bank-loan-empty"><div class="empty-icon">＋</div><h2>Empieza a organizar tus deudas</h2><p>Registra tu primer préstamo para ver aquí el avance, el saldo pendiente y cada cuota.</p><button class="primary" type="button" (click)="openBankLoanCreate()">Añadir mi primer préstamo</button></section>
            </section>
            <section *ngSwitchCase="'history'" class="module">
              <div class="heading">
                <div>
                  <small>CONSULTA</small>
                  <h1>Historial</h1>
                  <p>Préstamos liquidados y operaciones cerradas.</p>
                </div>
                <button class="secondary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/portfolio.pdf', 'Historial de operaciones')">Vista previa</button>
              </div>
              <section class="panel">
                <h2>Préstamos liquidados</h2>
                <p>{{ history().length }} operaciones cerradas</p>
                <div class="table history-table">
                  <div class="row head">
                    <span>Cliente</span><span>Capital</span><span>Total</span
                    ><span>Estado</span>
                  </div>
                  <div
                    class="row"
                    *ngFor="let l of history()"
                    (click)="openLoan(l)"
                  >
                    <span>{{ l.full_name }}</span
                    ><span>{{ money(l.principal) }}</span
                    ><span>{{ money(l.total_due) }}</span
                    ><span class="status" [class.paid-status]="l.status === 'PAID'" [class.inactive-status]="l.status === 'CANCELLED'">{{ l.status === 'CANCELLED' ? 'CANCELADO' : 'LIQUIDADO' }}</span>
                  </div>
                  <p *ngIf="!history().length">
                    Aún no hay préstamos liquidados.
                  </p>
                </div>
              </section>
            </section>
            <section *ngSwitchCase="'payments'" class="module payments-module">
              <div class="heading">
                <div>
                  <small>GESTIÓN</small>
                  <h1>Registrar pago</h1>
                  <p>Actualiza el saldo de tus préstamos.</p>
                </div>
                <button class="primary" type="button" (click)="showPayment.set(true)">＋ Registrar pago</button>
              </div>
              <div *ngIf="showPayment()" class="form-modal-backdrop" (click)="showPayment.set(false)"><section class="form-modal-card payment-form-modal" (click)="$event.stopPropagation()"><div class="form-modal-head"><div><small>COBRANZA</small><h2>Registrar pago</h2><p>Selecciona el préstamo y registra el importe recibido.</p></div><button type="button" class="modal-close" aria-label="Cerrar" (click)="showPayment.set(false)">×</button></div><form [formGroup]="paymentForm" (ngSubmit)="createPayment()" class="form-grid">
                  <label
                    >Préstamo<select
                      formControlName="loanId"
                      (change)="onPaymentLoanChange($any($event.target).value)"
                    >
                      <option value="">Selecciona préstamo</option>
                      <option *ngFor="let l of loans()" [value]="l.id">
                        {{ l.full_name }} — {{ money(l.outstanding_principal) }}
                      </option>
                    </select></label
                  ><label
                    >Importe<input
                      type="number"
                      min="0.01"
                      step="0.01"
                      formControlName="amount"
                      placeholder="0" /></label
                  ><label
                    >Método<select formControlName="paymentMethod">
                      <option value="CASH">Efectivo</option>
                      <option value="YAPE">Yape</option>
                      <option value="PLIN">Plin</option>
                      <option value="TRANSFER">Transferencia</option>
                    </select></label
                  ><button class="primary" [disabled]="paymentForm.invalid">
                    Registrar pago
                  </button>
                </form></section></div>
              <section
                *ngIf="section() === 'payments'"
                class="panel payment-history-panel"
              >
                <div class="payment-history-heading">
                  <div>
                    <h2>Historial de pagos</h2>
                    <p>{{ paymentHistory().length }} movimientos registrados</p>
                  </div>
                  <button class="primary report-button" type="button" (click)="openPdfPreview('/api/v1/reports/payments.pdf', 'Historial de pagos')">↓ Vista previa</button>
                </div>
                <div class="table payment-table">
                  <div class="row head">
                    <span>Cliente</span><span>Fecha</span><span>Importe</span
                    ><span>Método</span><span>Estado</span><span>Acciones</span>
                  </div>
                  <div class="row" *ngFor="let p of paymentHistory()">
                    <span>{{ p.full_name }}</span
                    ><span>{{ formatPaymentDateTime(p) }}</span
                    ><span>{{ money(p.amount) }}</span
                    ><span>{{ p.payment_method }}</span
                    ><span
                      class="status"
                      [class.inactive-status]="p.reversed_at"
                      >{{ p.reversed_at ? "REVERSADO" : "REGISTRADO" }}</span
                    ><span class="payment-actions"
                      ><button
                        type="button"
                        class="icon-action"
                        data-tooltip="Descargar voucher PDF"
                        aria-label="Descargar voucher PDF"
                        (click)="openPdfPreview('/api/v1/payments/' + paymentId(p) + '/receipt', 'Voucher de pago · ' + p.full_name)"
                      >
                        ▤</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        *ngIf="!p.reversed_at"
                        data-tooltip="Corregir fecha efectiva"
                        aria-label="Corregir fecha efectiva"
                        (click)="correctPaymentDate(p)"
                      >
                        ✎</button
                      ><button
                        type="button"
                        class="icon-action report-action"
                        *ngIf="!p.reversed_at"
                        data-tooltip="Corregir medio de pago"
                        aria-label="Corregir medio de pago"
                        (click)="correctPaymentMethod(p)"
                      >
                        ◇</button
                      ><button
                        type="button"
                        class="icon-action cancel-button"
                        *ngIf="!p.reversed_at"
                        data-tooltip="Revertir pago"
                        aria-label="Revertir pago"
                        (click)="reversePayment(p)"
                      >
                        ↶
                      </button></span
                    >
                  </div>
                  <p *ngIf="!paymentHistory().length">
                    Aún no hay pagos registrados.
                  </p>
                </div>
              </section>
            </section>
          </div>
          <div *ngIf="showPdfPreview()" class="pdf-preview-backdrop" (click)="closePdfPreview()">
            <section class="pdf-preview-modal" (click)="$event.stopPropagation()">
              <header><div><small>VISTA PREVIA</small><h2>{{ pdfPreviewTitle() }}</h2><p>Revisa el documento antes de imprimirlo o descargarlo.</p></div><button type="button" class="modal-close" aria-label="Cerrar vista previa" (click)="closePdfPreview()">×</button></header>
              <iframe class="pdf-preview-frame" [src]="pdfPreviewUrl()" title="Vista previa del reporte"></iframe>
              <footer><button type="button" class="secondary" (click)="printPdfPreview()">🖨 Imprimir</button><button type="button" class="primary" (click)="downloadPdfPreview()">↓ Descargar PDF</button></footer>
            </section>
          </div>
        </section>
      </main></ng-template
    >`,
})
export class AppComponent {
  readonly caneteDistricts = [
    "Asia", "Calango", "Cerro Azul", "Chilca", "Coayllo", "Imperial",
    "Lunahuaná", "Mala", "Nuevo Imperial", "Pacarán", "Quilmaná",
    "San Antonio", "San Luis", "San Vicente de Cañete", "Santa Cruz de Flores", "Zúñiga",
  ];
  readonly banks = ["BCP", "Interbank", "BBVA", "Banco Falabella", "Scotiabank", "BanBif", "Mibanco", "Caja Huancayo", "Caja Ica", "Caja Arequipa", "Otro"];
  private http = inject(HttpClient);
  private fb = inject(FormBuilder);
  private sanitizer = inject(DomSanitizer);
  loggedIn = signal(
    false,
  );
  authLoading = signal(true);
  loginLoading = signal(false);
  dashboardLoading = signal(true);
  section = signal("dashboard");
  loginError = signal("");
  showPassword = signal(false);
  accountMenu = signal(false);
  sidebarOpen = signal(false);
  clients = signal(0);
  capital = signal("S/ 0.00");
  placed = signal("S/ 0.00");
  collected = signal("S/ 0.00");
  available = signal("S/ 0.00");
  bankBalance = signal("S/ 0.00");
  bankLoan = signal<any>(null);
  bankLoans = signal<any[]>([]);
  bankLoanInstallments = signal<any[]>([]);
  bankLoanPaid = signal(0);
  bankLoanPending = signal(0);
  bankLoanSummary = signal<any>({ active_loans: 0, total_borrowed: 0, total_to_repay: 0, estimated_interest: 0, total_paid: 0, total_pending: 0 });
  profit = signal("S/ 0.00");
  projectedProfit = signal("S/ 0.00");
  paymentCount = signal(0);
  principalCollected = signal("S/ 0.00");
  interestCollected = signal("S/ 0.00");
  outstanding = signal("S/ 0.00");
  overdue = signal(0);
  overdueAmount = signal("S/ 0.00");
  dueToday = signal("S/ 0.00");
  dueTomorrow = signal("S/ 0.00");
  collectedThisMonth = signal("S/ 0.00");
  recoveryRate = signal("0.00");
  calculatedAt = signal("—");
  cashFlow = signal<any[]>([]);
  customers = signal<any[]>([]);
  loans = signal<any[]>([]);
  ownerLoans = signal<any[]>([]);
  history = signal<any[]>([]);
  paymentHistory = signal<any[]>([]);
  capitalContributions = signal<any[]>([]);
  expenses = signal<any[]>([]);
  cashClosing = signal<any>(null);
  cashClosingDate = signal(new Date().toISOString().slice(0, 10));
  capitalSummary = signal<any[]>([]);
  reportCustomerId = signal("");
  reportLoanId = signal("");
  showPdfPreview = signal(false);
  pdfPreviewTitle = signal("");
  pdfPreviewPath = signal("");
  pdfPreviewUrl = signal<SafeResourceUrl | null>(null);
  showCustomer = signal(false);
  showPayment = signal(false);
  editingCustomer = signal<any>(null);
  customerFilter = signal("active");
  showLoan = signal(false);
  showOwnerLoan = signal(false);
  showCapital = signal(false);
  showBankLoan = signal(false);
  showExpense = signal(false);
  showBankLoanDetail = signal(false);
  bankLoanEditingId = signal<string | null>(null);
  bankLoanScheduleEditing = signal(false);
  bankLoanScheduleDate = signal("");
  savingCustomer = signal(false);
  savingLoan = signal(false);
  savingOwnerLoan = signal(false);
  savingCapital = signal(false);
  savingBankLoan = signal(false);
  savingExpense = signal(false);
  savingCashClosing = signal(false);
  loanError = signal("");
  loanSimulationResult = signal<any>(null);
  loanSimulationLoading = signal(false);
  selectedLoan = signal<any>(null);
  installments = signal<any[]>([]);
  private customerListRequest = 0;
  private loanSimulationTimer?: ReturnType<typeof setTimeout>;
  private loanSimulationRequest = 0;
  loanDetailLoading = signal(false);
  private loanDetailRequest = 0;
  loginForm = this.fb.nonNullable.group({
    username: ["", [Validators.required]],
    password: ["", [Validators.required]],
  });
  customerForm = this.fb.nonNullable.group({
    fullName: ["", [Validators.required, Validators.minLength(3)]],
    dni: ["", [Validators.required, Validators.pattern(/^\d{8}$/)]],
    phone: ["", [Validators.required, Validators.pattern(/^9\d{8}$/)]],
    email: ["", [Validators.email]],
    // Se genera automáticamente con distrito, calle, lote y número.
    address: [""],
    addressReference: ["", [Validators.required, Validators.minLength(3)]],
    district: ["", [Validators.required]],
    street: ["", [Validators.required, Validators.minLength(3)]],
    lot: [""],
    houseNumber: [""],
    phoneIsYape: [false],
    phoneIsPlin: [false],
    alternatePhone: ["", [Validators.pattern(/^$|^9\d{8}$/)]],
    alternateWallet: [""],
    bankName: [""],
    accountType: [""],
    accountNumber: [""],
    cci: [""],
  });
  loanForm = this.fb.nonNullable.group({
    customerId: ["", [Validators.required]],
    principal: [null as any, [Validators.required, Validators.min(1)]],
    interestRate: [10, [Validators.required, Validators.min(0)]],
    ratePeriod: ["MONTHLY", [Validators.required]],
    termCount: [1, [Validators.required]],
    paymentFrequency: ["MONTHLY", [Validators.required]],
    disbursementDate: [new Date().toISOString().slice(0, 10)],
    firstDueDate: [
      new Date(Date.now() + 2592000000).toISOString().slice(0, 10),
      [Validators.required],
    ],
  });
  ownerLoanForm = this.fb.nonNullable.group({
    customerId: ["", [Validators.required]],
    principal: [null as any, [Validators.required, Validators.min(1)]],
    termCount: [1, [Validators.required, Validators.min(1)]],
    paymentFrequency: ["MONTHLY", [Validators.required]],
    firstDueDate: [new Date().toISOString().slice(0, 10), [Validators.required]],
  });
  paymentForm = this.fb.nonNullable.group({
    loanId: ["", [Validators.required]],
    amount: [null as any, [Validators.required, Validators.min(1)]],
    paymentMethod: ["CASH", [Validators.required]],
  });
  capitalForm = this.fb.nonNullable.group({
    contributor: ["GENERAL", [Validators.required]],
    amount: [null as any, [Validators.required, Validators.min(1)]],
    contributionDate: [
      new Date().toISOString().slice(0, 10),
      [Validators.required],
    ],
    notes: [""],
  });
  bankLoanForm = this.fb.nonNullable.group({
    lenderName: ["", [Validators.required, Validators.minLength(2)]],
    principal: [null as any, [Validators.required, Validators.min(1)]],
    installmentCount: [24, [Validators.required, Validators.min(1), Validators.max(360)]],
    installmentAmount: [null as any, [Validators.required, Validators.min(0.01)]],
    paidInstallments: [0, [Validators.required, Validators.min(0)]],
    startDate: [new Date().toISOString().slice(0, 10), [Validators.required]],
    firstDueDate: [new Date().toISOString().slice(0, 10), [Validators.required]],
  });
  expenseForm = this.fb.nonNullable.group({
    title: ["", [Validators.required, Validators.minLength(2)]],
    description: [""],
    amount: [null as any, [Validators.required, Validators.min(0.01)]],
    expenseDate: [new Date().toISOString().slice(0, 10), [Validators.required]],
  });
  cashClosingForm = this.fb.nonNullable.group({
    actualBalance: [null as any, [Validators.required, Validators.min(0)]],
    notes: [""],
  });
  constructor() {
    window.addEventListener("lendix:session-expired", () => {
      this.loggedIn.set(false);
      this.authLoading.set(false);
      this.loginError.set("Tu sesión expiró. Ingresa nuevamente.");
    });
    this.http.get("/api/v1/auth/me").subscribe({
      next: () => { this.loggedIn.set(true); this.authLoading.set(false); },
      error: () => { this.loggedIn.set(false); this.authLoading.set(false); },
    });
    effect(() => {
      if (this.loggedIn()) this.load();
    });
  }
  login() {
    if (this.loginLoading()) return;
    const v = this.loginForm.getRawValue();
    this.loginError.set("");
    this.loginLoading.set(true);
    this.http.get("/api/v1/auth/csrf").pipe(switchMap(() => this.http.post("/api/v1/auth/login", v, { responseType: "text" })), finalize(() => this.loginLoading.set(false))).subscribe({
      next: () => {
        this.loginForm.reset({ username: v.username, password: "" });
        this.loggedIn.set(true);
      },
      error: () => this.loginError.set("Usuario o contraseña incorrectos."),
    });
  }
  search() {
    LENDIX_ALERT.fire({
      title: "Buscar en Lendix",
      input: "search",
      inputPlaceholder: "Cliente, DNI o teléfono",
      showCancelButton: true,
      confirmButtonText: "Buscar",
      cancelButtonText: "Cerrar",
    }).then((result) => {
      if (!result.isConfirmed) return;
      const q = String(result.value || "").trim();
      if (!q) return;
      this.section.set("customers");
      this.http
        .get<any[]>(
          "/api/v1/customers?includeInactive=true&q=" + encodeURIComponent(q),
        )
        .subscribe({
          next: (d) => this.customers.set(d),
          error: () =>
            LENDIX_ALERT.fire("Error", "No se pudo realizar la búsqueda.", "error"),
        });
    });
  }
  showNotifications() {
    this.http.get<any[]>("/api/v1/notifications/upcoming").subscribe({
      next: (list) => {
        const html = list.length
          ? list
              .map(
                (x) =>
                  "<p><b>" +
                  this.escapeHtml(x.full_name) +
                  "</b><br>Cuota " +
                  this.escapeHtml(x.installment_number) +
                  " · " +
                  this.escapeHtml(this.money(x.amount_due)) +
                  " · " +
                  this.escapeHtml(x.due_date) +
                  "</p>",
              )
              .join("")
          : "<p>No hay pagos que venzan mañana.</p>";
        LENDIX_ALERT.fire({
          title: "Avisos de pagos",
          html,
          confirmButtonText: "Entendido",
        });
      },
      error: () =>
        LENDIX_ALERT.fire("Error", "No se pudieron cargar los avisos.", "error"),
    });
  }
  restoreCustomer(id: string) {
    this.http.post("/api/v1/customers/" + id + "/restore", {}).subscribe({
      next: () => {
        LENDIX_ALERT.fire(
          "Cliente restaurado",
          "El cliente volvió a estar activo.",
          "success",
        );
        this.loadCustomers();
      },
      error: () =>
        LENDIX_ALERT.fire("Error", "No se pudo restaurar el cliente.", "error"),
    });
  }
  removeCustomer(id: string) {
    LENDIX_ALERT.fire({
      title: "¿Eliminar cliente?",
      text: "Se aplicará una eliminación lógica y podrás restaurarlo.",
      showCancelButton: true,
      confirmButtonText: "Eliminar",
      cancelButtonText: "Cancelar",
    }).then((result) => {
      if (!result.isConfirmed) return;
      this.http.delete("/api/v1/customers/" + id).subscribe({
        next: () => {
          LENDIX_ALERT.fire(
            "Cliente eliminado",
            "Puedes restaurarlo desde esta lista.",
            "success",
          );
          this.loadCustomers();
        },
        error: () =>
          LENDIX_ALERT.fire("Error", "No se pudo eliminar el cliente.", "error"),
      });
    });
  }
  logout() {
    this.http.get<{ token: string }>("/api/v1/auth/csrf").pipe(
      switchMap(({ token }) => this.http.post("/api/v1/auth/logout", {}, {
        responseType: "text",
        headers: { "X-XSRF-TOKEN": token },
      })),
    ).subscribe({
      next: () => this.finishLogout(),
      error: () => this.finishLogout(),
    });
  }
  navigate(section: string) {
    this.section.set(section);
    this.sidebarOpen.set(false);
  }
  private finishLogout() {
    this.loggedIn.set(false);
    this.accountMenu.set(false);
    this.sidebarOpen.set(false);
    this.section.set("dashboard");
    this.loginForm.reset({ username: "", password: "" });
  }
  load() {
    this.dashboardLoading.set(true);
    this.http.get<any>("/api/v1/dashboard").subscribe({
      next: (d) => {
        this.clients.set(+d.active_customers || 0);
        this.capital.set(this.money(d.total_capital));
        this.placed.set(this.money(d.capital_placed));
        this.collected.set(this.money(d.collected));
        this.available.set(this.money(d.available_capital));
        this.bankBalance.set(this.money(d.bank_balance ?? d.available_capital));
        this.profit.set(this.money(d.interest_collected));
        this.projectedProfit.set(this.money(d.projected_profit));
        this.paymentCount.set(+d.payment_count || 0);
        this.principalCollected.set(this.money(d.principal_collected));
        this.interestCollected.set(this.money(d.interest_collected));
        this.outstanding.set(this.money(d.outstanding));
        this.overdue.set(+d.overdue_loans || 0);
        this.overdueAmount.set(this.money(d.overdue_amount));
        this.dueToday.set(this.money(d.due_today));
        this.dueTomorrow.set(this.money(d.due_tomorrow));
        this.collectedThisMonth.set(this.money(d.collected_this_month));
        this.recoveryRate.set(Number(d.recovery_rate || 0).toFixed(2));
        this.calculatedAt.set(d.calculated_at ? new Date(d.calculated_at).toLocaleString("es-PE") : "—");
      },
      error: () => this.dashboardLoading.set(false),
      complete: () => this.dashboardLoading.set(false),
    });
    this.http.get<any[]>("/api/v1/dashboard/cash-flow").subscribe({
      next: (rows) => this.cashFlow.set(rows || []),
      error: () => this.cashFlow.set([]),
    });
    this.loadSection(this.section());
  }
  loadSection(section: string) {
    if (section === "expenses") {
      this.loadExpenses();
      return;
    }
    if (section === "cash-closing") {
      this.loadCashClosing();
      return;
    }
    if (section === "customers") {
      this.loadCustomers();
      return;
    }
    if (section === "loans" || section === "owner-loans" || section === "payments") {
      this.loadCustomers();
      this.http.get<any[]>("/api/v1/loans?status=ACTIVE").subscribe({
        next: (d) => {
          const active = d.filter((x) => x.status !== "PAID");
          this.loans.set(active);
          this.ownerLoans.set(active.filter((x) => this.isOwnerName(x.full_name)));
        },
        error: () => {},
      });
      if (section === "payments") this.loadPayments();
      return;
    }
    if (section === "history") {
      this.http.get<any[]>("/api/v1/loans").subscribe({
        next: (d) => this.history.set(d.filter((x) => x.status === "PAID" || x.status === "CANCELLED")),
        error: () => {},
      });
      return;
    }
    if (section === "capital") this.loadCapital();
    if (section === "bank-loan") this.loadBankLoan();
  }
  loadBankLoan() {
    this.http.get<any>("/api/v1/bank-loans/summary").subscribe({
      next: (summary) => this.bankLoanSummary.set(summary || {}),
      error: () => this.bankLoanSummary.set({ active_loans: 0, total_borrowed: 0, total_to_repay: 0, estimated_interest: 0, total_paid: 0, total_pending: 0 })
    });
    this.http.get<any[]>("/api/v1/bank-loans").subscribe({
      next: (loans) => {
        this.bankLoans.set(loans || []);
        const current = loans?.find((item) => item.id === this.bankLoan()?.id) || loans?.[0] || null;
        this.bankLoan.set(current);
        if (!current) {
          this.bankLoanInstallments.set([]);
          return;
        }
        this.http.get<any[]>(`/api/v1/bank-loans/${current.id}/installments`).subscribe({
          next: (rows) => {
            this.bankLoanInstallments.set(rows);
            this.bankLoanPaid.set(rows.filter((x) => x.status === "PAID").reduce((sum, x) => sum + Number(x.amount_due || 0), 0));
            this.bankLoanPending.set(rows.filter((x) => x.status !== "PAID").reduce((sum, x) => sum + Number(x.amount_due || 0), 0));
          },
          error: () => this.bankLoanInstallments.set([]),
        });
      },
      error: () => {
        this.bankLoan.set(null);
        this.bankLoanInstallments.set([]);
      },
    });
  }
  selectBankLoan(loan: any) {
    this.bankLoan.set(loan);
    this.http.get<any[]>(`/api/v1/bank-loans/${loan.id}/installments`).subscribe({
      next: (rows) => {
        this.bankLoanInstallments.set(rows);
        this.bankLoanPaid.set(rows.filter((x) => x.status === "PAID").reduce((sum, x) => sum + Number(x.amount_due || 0), 0));
        this.bankLoanPending.set(rows.filter((x) => x.status !== "PAID").reduce((sum, x) => sum + Number(x.amount_due || 0), 0));
      },
      error: () => this.bankLoanInstallments.set([]),
    });
  }
  bankLoanTotal() {
    return this.bankLoanInstallments().reduce((sum, item) => sum + Number(item.amount_due || 0), 0);
  }
  openBankLoanCreate() {
    this.bankLoanEditingId.set(null);
    this.bankLoanForm.reset({ lenderName: "", principal: null as any, installmentCount: 24, installmentAmount: null as any, paidInstallments: 0, startDate: new Date().toISOString().slice(0, 10), firstDueDate: new Date().toISOString().slice(0, 10) });
    this.showBankLoan.set(true);
  }
  openBankLoanEdit(loan: any) {
    if (!loan) return;
    this.bankLoanEditingId.set(loan.id);
    this.bankLoanForm.reset({ lenderName: loan.lender_name || "", principal: Number(loan.principal), installmentCount: Number(loan.installment_count), installmentAmount: Number(loan.installment_amount), paidInstallments: Number(loan.paid_count || 0), startDate: loan.start_date || new Date().toISOString().slice(0, 10), firstDueDate: this.bankLoanInstallments()[0]?.due_date || new Date().toISOString().slice(0, 10) });
    this.showBankLoanDetail.set(false);
    this.showBankLoan.set(true);
  }
  saveBankLoan() {
    if (this.bankLoanEditingId()) {
      this.updateBankLoan();
      return;
    }
    this.createBankLoan();
  }
  updateBankLoan() {
    const id = this.bankLoanEditingId();
    if (!id || this.bankLoanForm.invalid || this.savingBankLoan()) return;
    this.savingBankLoan.set(true);
    this.http.put(`/api/v1/bank-loans/${id}`, this.bankLoanForm.getRawValue()).subscribe({
      next: () => {
        this.savingBankLoan.set(false);
        this.showBankLoan.set(false);
        this.bankLoanEditingId.set(null);
        this.loadBankLoan();
        LENDIX_ALERT.fire({ icon: "success", title: "Préstamo actualizado", text: "Los datos quedaron guardados sin perder tus pagos.", timer: 1900, showConfirmButton: false });
      },
      error: (e) => {
        this.savingBankLoan.set(false);
        LENDIX_ALERT.fire("No se pudo actualizar", e?.error?.message || "Revisa los datos del préstamo.", "error");
      },
    });
  }
  updateBankLoanInstallmentDueDate(installment: any, dueDate: string) {
    const loan = this.bankLoan();
    if (!loan || !installment?.id || !dueDate || dueDate === installment.due_date) return;
    this.http.put(`/api/v1/bank-loans/${loan.id}/installments/${installment.id}`, { dueDate }).subscribe({
      next: () => {
        installment.due_date = dueDate;
        LENDIX_ALERT.fire({ icon: "success", title: "Vencimiento actualizado", text: `La cuota ${installment.installment_number} ahora vence el ${dueDate}.`, timer: 1700, showConfirmButton: false });
      },
      error: (e) => LENDIX_ALERT.fire("No se pudo actualizar", e?.error?.message || "Revisa la fecha de vencimiento.", "error"),
    });
  }
  openBankLoanScheduleEditor() {
    const firstDueDate = this.bankLoanInstallments()[0]?.due_date;
    if (!firstDueDate) return;
    this.bankLoanScheduleDate.set(firstDueDate);
    this.bankLoanScheduleEditing.set(true);
  }
  applyBankLoanSchedule() {
    const loan = this.bankLoan();
    const firstDueDate = this.bankLoanScheduleDate();
    if (!loan || !firstDueDate) return;
    this.http.put(`/api/v1/bank-loans/${loan.id}/schedule`, { firstDueDate }).subscribe({
      next: () => {
        this.bankLoanScheduleEditing.set(false);
        this.loadBankLoan();
        LENDIX_ALERT.fire({ icon: "success", title: "Cronograma actualizado", text: "Se actualizaron todas las fechas de vencimiento.", timer: 1900, showConfirmButton: false });
      },
      error: (e) => LENDIX_ALERT.fire("No se pudo actualizar", e?.error?.message || "Revisa la fecha del primer vencimiento.", "error"),
    });
  }
  createBankLoan() {
    if (this.bankLoanForm.invalid || this.savingBankLoan()) return;
    this.savingBankLoan.set(true);
    this.http.post("/api/v1/bank-loans", this.bankLoanForm.getRawValue()).subscribe({
      next: () => {
        this.savingBankLoan.set(false);
        this.showBankLoan.set(false);
        this.bankLoanForm.reset({ lenderName: "", principal: null as any, installmentCount: 24, installmentAmount: null as any, paidInstallments: 0, startDate: new Date().toISOString().slice(0, 10), firstDueDate: new Date().toISOString().slice(0, 10) });
        this.loadBankLoan();
        LENDIX_ALERT.fire({ icon: "success", title: "Obligación registrada", text: "Ya puedes seleccionar el préstamo y marcar sus cuotas.", timer: 1900, showConfirmButton: false });
      },
      error: (e) => {
        this.savingBankLoan.set(false);
        LENDIX_ALERT.fire("No se pudo registrar", e?.error?.message || "Revisa los datos del préstamo.", "error");
      },
    });
  }
  bankLoanPaidCount() {
    return this.bankLoanInstallments().filter((x) => x.status === "PAID").length;
  }
  bankLoanNextInstallment() {
    return this.bankLoanInstallments().find((item) => item.status !== "PAID")?.installment_number || null;
  }
  bankLoanProgressPercent(loan: any) {
    const total = Number(loan?.installment_count || 0);
    return total ? Math.round((Number(loan?.paid_count || 0) / total) * 100) : 0;
  }
  payBankLoanInstallment(installment: any) {
    const loan = this.bankLoan();
    if (!loan || installment?.status === "PAID") return;
    const today = new Date().toISOString().slice(0, 10);
    LENDIX_ALERT.fire({
      title: `¿Marcar cuota ${installment.installment_number} como pagada?`,
      text: `${this.money(installment.amount_due)} se descontará del dinero estimado en banca. Indica cuándo realizaste el pago.`,
      icon: "warning",
      input: "date",
      inputLabel: "Fecha real del pago",
      inputValue: today,
      inputAttributes: { max: today },
      inputValidator: (value: string) => !value ? "Selecciona la fecha del pago" : undefined,
      showCancelButton: true,
      confirmButtonText: "Sí, marcar pagada",
      cancelButtonText: "Cancelar",
    }).then((result) => {
      if (!result.isConfirmed) return;
      this.http.post(`/api/v1/bank-loans/${loan.id}/installments/${installment.id}/pay`, { paidAt: result.value || today }).subscribe({
        next: () => {
          this.loadBankLoan();
          this.load();
          LENDIX_ALERT.fire({ icon: "success", title: "Cuota pagada", text: "La salida se descontó de banca.", timer: 1700, showConfirmButton: false });
        },
        error: (e) => LENDIX_ALERT.fire("No se pudo registrar", e?.error?.message || "La cuota puede haber sido pagada previamente.", "error"),
      });
    });
  }
  loadPayments() {
    this.http
      .get<any[]>("/api/v1/payments")
      .subscribe({
        next: (d) => this.paymentHistory.set(d),
        error: () => this.paymentHistory.set([]),
      });
  }
  paymentId(payment: any): string | null {
    const id = payment?.id ?? payment?.payment_id ?? payment?.paymentId;
    return id ? String(id) : null;
  }
  formatPaymentDateTime(payment: any) {
    const created = payment?.created_at || payment?.createdAt;
    if (created) {
      return new Intl.DateTimeFormat("es-PE", {
        dateStyle: "short",
        timeStyle: "short",
        hour12: true,
        timeZone: "America/Lima",
      }).format(new Date(created));
    }
    return payment?.paid_at || "—";
  }
  downloadPaymentPdf(id: string) {
    this.http
      .get("/api/v1/payments/" + id + "/receipt", { responseType: "blob" })
      .subscribe({
        next: (blob) => {
          const url = URL.createObjectURL(blob);
          const a = document.createElement("a");
          a.href = url;
          a.download = "voucher-lendix-" + id + ".pdf";
          a.click();
          URL.revokeObjectURL(url);
        },
        error: () =>
          LENDIX_ALERT.fire("Error", "No se pudo descargar el voucher.", "error"),
      });
  }
  openPdfPreview(path: string, title: string) {
    this.pdfPreviewPath.set(path);
    this.pdfPreviewTitle.set(title);
    this.showPdfPreview.set(true);
    this.pdfPreviewUrl.set(null);
    this.http.get(path, { responseType: "blob" }).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        this.pdfObjectUrl = url;
        this.pdfPreviewUrl.set(this.sanitizer.bypassSecurityTrustResourceUrl(url));
      },
      error: () => {
        this.closePdfPreview();
        LENDIX_ALERT.fire("Error", "No se pudo cargar la vista previa.", "error");
      },
    });
  }
  private pdfObjectUrl = "";
  closePdfPreview() {
    this.showPdfPreview.set(false);
    this.pdfPreviewUrl.set(null);
    this.pdfPreviewPath.set("");
    if (this.pdfObjectUrl) URL.revokeObjectURL(this.pdfObjectUrl);
    this.pdfObjectUrl = "";
  }
  printPdfPreview() {
    const frame = document.querySelector<HTMLIFrameElement>(".pdf-preview-frame");
    frame?.contentWindow?.focus();
    frame?.contentWindow?.print();
  }
  downloadPdfPreview() {
    const path = this.pdfObjectUrl;
    if (!path) return;
    const a = document.createElement("a");
    a.href = path;
    a.download = this.pdfPreviewTitle().toLowerCase().replace(/[^a-z0-9]+/gi, "-") + ".pdf";
    a.click();
  }
  correctPaymentDate(payment: any) {
    const id = this.paymentId(payment);
    if (!id) {
      LENDIX_ALERT.fire("No se pudo corregir", "Este movimiento no tiene identificador. Recarga la página e inténtalo nuevamente.", "error");
      return;
    }
    LENDIX_ALERT.fire({
      title: "Corregir fecha efectiva",
      text: "Usa la fecha en la que el cliente realmente pagó.",
      input: "date",
      inputValue: payment.paid_at,
      showCancelButton: true,
      confirmButtonText: "Guardar fecha",
      cancelButtonText: "Cancelar",
      inputValidator: (value) => (!value ? "Selecciona una fecha" : undefined),
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Corrigiendo pago",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .put("/api/v1/payments/" + encodeURIComponent(id) + "/date", {
          paidAt: result.value,
        })
        .subscribe({
          next: () => {
            this.loadPayments();
            this.loadCustomers();
            LENDIX_ALERT.fire({
              icon: "success",
              title: "Fecha corregida",
              text: "La puntualidad y el score usarán la fecha efectiva.",
              timer: 1800,
              showConfirmButton: false,
            });
          },
          error: (e) =>
            LENDIX_ALERT.fire(
              "No se pudo corregir",
              e?.error?.message || "El pago no existe o ya fue revertido.",
              "error",
            ),
        });
    });
  }
  correctPaymentMethod(payment: any) {
    const id = this.paymentId(payment);
    if (!id) {
      LENDIX_ALERT.fire("No se pudo corregir", "Este movimiento no tiene identificador. Recarga la página e inténtalo nuevamente.", "error");
      return;
    }
    LENDIX_ALERT.fire({
      title: "Corregir medio de pago",
      text: "Solo cambiará el medio registrado; el importe y el saldo no se modificarán.",
      input: "select",
      inputOptions: {
        CASH: "Efectivo",
        YAPE: "Yape",
        PLIN: "Plin",
        TRANSFER: "Transferencia",
      },
      inputValue: payment.payment_method || "CASH",
      showCancelButton: true,
      confirmButtonText: "Guardar medio",
      cancelButtonText: "Cancelar",
    }).then((result) => {
      if (!result.isConfirmed || !result.value) return;
      LENDIX_ALERT.fire({
        title: "Actualizando pago",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .put("/api/v1/payments/" + encodeURIComponent(id) + "/method", {
          paymentMethod: result.value,
        })
        .subscribe({
          next: () => {
            this.loadPayments();
            LENDIX_ALERT.fire({
              icon: "success",
              title: "Medio de pago corregido",
              text: "El voucher mostrará el nuevo medio.",
              timer: 1800,
              showConfirmButton: false,
            });
          },
          error: (e) =>
            LENDIX_ALERT.fire(
              "No se pudo corregir",
              e?.error?.message || "El pago no existe o ya fue revertido.",
              "error",
            ),
        });
    });
  }
  reversePayment(payment: any) {
    const id = this.paymentId(payment);
    if (!id) {
      LENDIX_ALERT.fire("No se pudo revertir", "Este movimiento no tiene identificador. Recarga la página e inténtalo nuevamente.", "error");
      return;
    }
    LENDIX_ALERT.fire({
      title: "¿Revertir pago?",
      text: "El importe volverá a la cuota y se recalculará el saldo.",
      input: "text",
      inputPlaceholder: "Motivo de reversión",
      showCancelButton: true,
      confirmButtonText: "Revertir",
      cancelButtonText: "Cancelar",
      inputValidator: (value) =>
        !value?.trim() ? "Indica el motivo" : undefined,
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Revirtiendo pago",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .post("/api/v1/payments/" + encodeURIComponent(id) + "/reverse", {
          reason: result.value,
        })
        .subscribe({
          next: () => {
            this.loadPayments();
            this.load();
            LENDIX_ALERT.fire(
              "Pago revertido",
              "La operación quedó registrada en auditoría.",
              "success",
            );
          },
          error: () =>
            LENDIX_ALERT.fire("Error", "No se pudo revertir el pago.", "error"),
        });
    });
  }
  previewLiquidation() {
    const loan = this.selectedLoan();
    if (!loan) return;
    this.http
      .get<any>("/api/v1/loans/" + loan.id + "/early-settlement")
      .subscribe({
        next: (q) => {
          LENDIX_ALERT.fire({
            title: "Liquidación anticipada",
            html:
              "<div style='text-align:left'>Capital pendiente: <b>" +
              this.money(q.principal) +
              "</b><br>Interés calculado: <b>" +
              this.money(q.estimatedInterest) +
              "</b><hr><strong>Total a pagar: " +
              this.money(q.estimatedTotal) +
              "</strong></div>",
            icon: "info",
            showCancelButton: true,
            confirmButtonText: "Confirmar liquidación",
            cancelButtonText: "Volver",
          }).then((result) => {
            if (!result.isConfirmed) return;
            LENDIX_ALERT.fire({
              title: "Procesando",
              allowOutsideClick: false,
              didOpen: () => LENDIX_ALERT.showLoading(),
            });
            this.http
              .post("/api/v1/loans/" + loan.id + "/early-settlement", {})
              .subscribe({
                next: () => {
                  LENDIX_ALERT.fire(
                    "Préstamo liquidado",
                    "El préstamo quedó en historial.",
                    "success",
                  );
                  this.selectedLoan.set(null);
                  this.load();
                },
                error: () =>
                  LENDIX_ALERT.fire(
                    "Error",
                    "No se pudo liquidar el préstamo.",
                    "error",
                  ),
              });
          });
        },
        error: () =>
          LENDIX_ALERT.fire("Error", "No se pudo calcular la liquidación.", "error"),
      });
  }
  openLoan(l: any) {
    const requestId = ++this.loanDetailRequest;
    this.selectedLoan.set(null);
    this.installments.set([]);
    this.loanDetailLoading.set(true);
    this.http
      .get<any[]>("/api/v1/loans/" + l.id + "/installments")
      .subscribe({
        next: (d) => {
          if (requestId !== this.loanDetailRequest) return;
          this.installments.set(d);
          this.selectedLoan.set(l);
          this.loanDetailLoading.set(false);
        },
        error: (e) => {
          if (requestId !== this.loanDetailRequest) return;
          this.installments.set([]);
          this.loanDetailLoading.set(false);
          LENDIX_ALERT.fire("No se pudo cargar", this.apiErrorMessage(e) || "No se pudo cargar el detalle del préstamo.", "error");
        },
      });
  }
  closeLoanDetail() {
    this.loanDetailRequest++;
    this.loanDetailLoading.set(false);
    this.selectedLoan.set(null);
    this.installments.set([]);
  }
  loadCustomers() {
    const requestId = ++this.customerListRequest;
    this.http
      .get<any[]>("/api/v1/customers?includeInactive=true")
      .subscribe({
        next: (d) => { if (requestId === this.customerListRequest) this.customers.set(d); },
        error: () => {},
      });
  }
  filteredCustomers() {
    const filter = this.customerFilter();
    return this.customers().filter(
      (c) => filter === "all" || (filter === "active" ? c.active : !c.active),
    );
  }
  activeCustomers() {
    return this.customers().filter((c) => c.active);
  }
  lowScoreCustomers() {
    return this.activeCustomers().filter((c) => this.customerScoreValue(c) < 600);
  }
  selectedReportCustomer() {
    return this.activeCustomers().find((c) => String(c.id) === this.reportCustomerId()) || null;
  }
  selectedReportLoan() {
    return this.loans().find((l) => String(l.id) === this.reportLoanId()) || null;
  }
  customerFilterLabel() {
    return this.customerFilter() === "inactive"
      ? "Clientes inactivos"
      : this.customerFilter() === "all"
        ? "Todos los clientes"
        : "Clientes activos";
  }
  setCustomerFilter(value: string) {
    this.customerFilter.set(value);
  }
  private apiErrorMessage(error: any): string {
    const payload = error?.error;
    if (error?.status === 401) return "Tu sesión terminó. Ingresa nuevamente para guardar los cambios.";
    if (error?.status === 403) return "La sesión de seguridad expiró. Recarga la página e inicia sesión nuevamente.";
    if (typeof payload === "string" && payload.trim() && payload.trim().toLowerCase() !== "access denied") return payload;
    if (typeof payload?.message === "string" && payload.message.trim()) return payload.message;
    if (payload?.errors && typeof payload.errors === "object") {
      return Object.values(payload.errors).filter(Boolean).join("<br>");
    }
    return "";
  }
  customerScoreValue(c: any) {
    const paid = Number(c.paid_installments || 0),
      late = Number(c.late_installments || 0),
      early = Number(c.early_installments || 0);
    if (!paid) return 600;
    return Math.max(
      300,
      Math.min(850, Math.round(600 + early * 30 - late * 80)),
    );
  }
  customerRisk(c: any) {
    const score = this.customerScoreValue(c);
    return score >= 750
      ? "Riesgo bajo"
      : score >= 600
        ? "Riesgo medio"
        : "Riesgo alto";
  }
  customerRiskClass(c: any) {
    const score = this.customerScoreValue(c);
    return score >= 750
      ? "score-low"
      : score >= 600
        ? "score-medium"
        : "score-high";
  }
  customerScore(c: any) {
    return this.customerScoreValue(c) + " pts";
  }
  customerReportImage(c: any) {
    const canvas = document.createElement("canvas");
    canvas.width = 1200;
    canvas.height = 760;
    const ctx = canvas.getContext("2d")!;
    const score = this.customerScoreValue(c),
      risk = this.customerRisk(c),
      tone = score >= 750 ? "#327986" : score >= 600 ? "#d79728" : "#d65361";
    ctx.fillStyle = "#f3faf8";
    ctx.fillRect(0, 0, 1200, 760);
    ctx.fillStyle = "#123744";
    ctx.fillRect(0, 0, 1200, 170);
    ctx.fillStyle = "#327986";
    ctx.fillRect(60, 48, 62, 62);
    ctx.fillStyle = "#123744";
    ctx.font = "bold 44px Arial";
    ctx.fillText("L", 79, 94);
    ctx.fillStyle = "#fff";
    ctx.font = "bold 38px Arial";
    ctx.fillText("LENDIX", 145, 89);
    ctx.font = "18px Arial";
    ctx.fillText("Reporte de comportamiento crediticio", 145, 120);
    ctx.fillStyle = "#123744";
    ctx.font = "bold 34px Arial";
    ctx.fillText(String(c.full_name || ""), 60, 245);
    ctx.font = "22px Arial";
    ctx.fillText("DNI: " + String(c.dni || "—"), 60, 285);
    ctx.fillText("Teléfono: " + String(c.phone || "—"), 60, 320);
    ctx.fillStyle = "#fff";
    ctx.fillRect(60, 370, 1080, 170);
    ctx.fillStyle = tone;
    ctx.beginPath();
    ctx.arc(145, 455, 24, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = "#123744";
    ctx.font = "bold 30px Arial";
    ctx.fillText("SCORE CREDITICIO", 200, 435);
    ctx.font = "bold 42px Arial";
    ctx.fillText(score + " puntos", 200, 490);
    ctx.font = "24px Arial";
    ctx.fillText(risk, 700, 465);
    ctx.font = "20px Arial";
    ctx.fillStyle = "#6c8589";
    ctx.fillText(
      "Pagos puntuales: " + Number(c.on_time_installments || 0),
      60,
      620,
    );
    ctx.fillText("Retrasos: " + Number(c.late_installments || 0), 390, 620);
    ctx.fillText(
      "Cuotas pendientes: " + Number(c.pending_installments || 0),
      650,
      620,
    );
    ctx.fillStyle = "#123744";
    ctx.font = "18px Arial";
    ctx.fillText(
      "Lendix · Evaluación interna basada en el historial registrado",
      60,
      700,
    );
    const image = canvas.toDataURL("image/png");
    LENDIX_ALERT.fire({
      title: "Reporte del cliente",
      html:
        '<img class="voucher-preview" src="' +
        image +
        '"><div class="voucher-actions"><button id="download-customer-report" class="swal2-confirm swal2-styled">Descargar imagen</button><button id="copy-customer-report" class="swal2-cancel swal2-styled">Copiar imagen</button></div>',
      showConfirmButton: false,
      showCloseButton: true,
      didOpen: () => {
        document
          .getElementById("download-customer-report")
          ?.addEventListener("click", () => {
            const a = document.createElement("a");
            a.download = "reporte-cliente-" + c.dni + ".png";
            a.href = image;
            a.click();
          });
        document
          .getElementById("copy-customer-report")
          ?.addEventListener("click", async () => {
            try {
              const blob = await (await fetch(image)).blob();
              await navigator.clipboard.write([
                new ClipboardItem({ "image/png": blob }),
              ]);
              LENDIX_ALERT.fire({
                icon: "success",
                title: "Imagen copiada",
                timer: 1200,
                showConfirmButton: false,
              });
            } catch (e) {
              LENDIX_ALERT.showValidationMessage(
                "No se pudo copiar; descarga la imagen",
              );
            }
          });
      },
    });
  }
  editCustomer(c: any) {
    this.editingCustomer.set(c);
    this.customerForm.patchValue({
      fullName: c.full_name,
      dni: c.dni,
      phone: c.phone,
      email: c.email || "",
      address: c.address || "",
      addressReference: c.address_reference || "",
      district: c.district || "",
      street: c.street || "",
      lot: c.lot || "",
      houseNumber: c.house_number || "",
      phoneIsYape: !!c.phone_is_yape,
      phoneIsPlin: !!c.phone_is_plin,
      alternatePhone: c.alternate_phone || "",
      alternateWallet: c.alternate_wallet || "",
      bankName: c.bank_name || "",
      accountType: c.account_type || "",
      accountNumber: c.account_number || "",
      cci: c.cci || "",
    });
    this.showCustomer.set(true);
  }
  cancelCustomerEdit() {
    this.editingCustomer.set(null);
    this.showCustomer.set(false);
    this.customerForm.reset();
  }
  createCustomer() {
    if (this.savingCustomer()) return;
    this.customerForm.controls.address.setValue(this.composeCustomerAddress());
    if (this.customerForm.invalid) {
      this.customerForm.markAllAsTouched();
      const errors: string[] = [];
      const c = this.customerForm.controls;
      if (c.fullName.invalid)
        errors.push(
          "• Nombre completo: es obligatorio y debe tener al menos 3 caracteres",
        );
      if (c.dni.invalid)
        errors.push("• DNI: debe contener exactamente 8 dígitos");
      if (c.phone.invalid)
        errors.push("• Teléfono: debe contener 9 dígitos y comenzar con 9");
      if (c.address.invalid)
        errors.push("• Dirección: es obligatoria");
      if (c.addressReference.invalid)
        errors.push("• Referencia: indica una referencia de ubicación");
      if (c.district.invalid) errors.push("• Distrito: selecciona uno de Cañete");
      if (c.street.invalid) errors.push("• Calle: es obligatoria");
      if (c.alternatePhone.invalid) errors.push("• Segundo celular: debe comenzar con 9 y tener 9 dígitos");
      if (c.email.invalid) errors.push("• Correo: tiene un formato inválido");
      LENDIX_ALERT.fire({
        title: "Revisa los datos",
        html: errors.join("<br>"),
        icon: "warning",
        confirmButtonText: "Entendido",
      });
      return;
    }
    this.savingCustomer.set(true);
    const editing = this.editingCustomer();
    const customerData = {
      ...this.customerForm.getRawValue(),
      fullName: this.customerForm.controls.fullName.value
        .replace(/[^\p{L}\p{M} '\-]/gu, "")
        .replace(/\s+/g, " ")
        .trim(),
    };
    const request = editing
      ? this.http.put(
          "/api/v1/customers/" + editing.id,
          customerData,
        )
      : this.http.post("/api/v1/customers", {
          ...customerData,
          requestId: crypto.randomUUID(),
        });
    LENDIX_ALERT.fire({
      title: editing ? "Actualizando cliente" : "Guardando cliente",
      text: "Conectando con Lendix...",
      allowOutsideClick: false,
      allowEscapeKey: false,
      didOpen: () => LENDIX_ALERT.showLoading(),
    });
    request.subscribe({
      next: () => {
        this.savingCustomer.set(false);
        this.editingCustomer.set(null);
        this.showCustomer.set(false);
        this.customerForm.reset();
        this.load();
        LENDIX_ALERT.fire({
          title: editing ? "Cliente actualizado" : "Cliente guardado",
          text: "La información se guardó correctamente.",
          icon: "success",
          timer: 1600,
          showConfirmButton: false,
        });
      },
      error: (e) => {
        this.savingCustomer.set(false);
        const message =
          this.apiErrorMessage(e) ||
          "No se pudo guardar el cliente. Revisa los datos e inténtalo nuevamente.";
        LENDIX_ALERT.fire({
          title: "No se pudo guardar",
          html:
            message +
            "<br><br>Corrige el dato indicado e inténtalo nuevamente.",
          icon: "error",
          confirmButtonText: "Entendido",
        });
      },
    });
  }
  private composeCustomerAddress() {
    const c = this.customerForm.controls;
    return [c.street.value, c.lot.value ? `Mz/Lote ${c.lot.value}` : "", c.houseNumber.value ? `N.º ${c.houseNumber.value}` : "", c.district.value].filter(Boolean).join(", ");
  }
  createLoan() {
    if (this.loanForm.invalid || this.savingLoan()) return;
    this.savingLoan.set(true);
    this.loanError.set("");
    LENDIX_ALERT.fire({
      title: "Creando préstamo",
      text: "Guardando operación...",
      allowOutsideClick: false,
      didOpen: () => LENDIX_ALERT.showLoading(),
    });
    const payload = {
      ...this.loanForm.getRawValue(),
      requestId: crypto.randomUUID(),
    };
    this.http.post("/api/v1/loans", payload).subscribe({
      next: () => {
        this.savingLoan.set(false);
        this.loanSimulationResult.set(null);
        LENDIX_ALERT.fire(
          "Préstamo creado",
          "La operación se registró correctamente.",
          "success",
        );
        this.showLoan.set(false);
        this.loanForm.reset({
          customerId: "",
          principal: null,
          interestRate: 10,
          ratePeriod: "MONTHLY",
          termCount: 1,
          paymentFrequency: "MONTHLY",
          disbursementDate: new Date().toISOString().slice(0, 10),
          firstDueDate: new Date(Date.now() + 2592000000)
            .toISOString()
            .slice(0, 10),
        });
        this.load();
      },
      error: (e) => {
        this.savingLoan.set(false);
        const message =
          this.apiErrorMessage(e) ||
          "No se pudo conectar con la base de datos. Intenta nuevamente.";
        this.loanError.set(message);
        LENDIX_ALERT.fire("No se pudo crear", message, "error");
      },
    });
  }
  ownerCustomers() {
    return this.customers().filter((c) => this.isOwnerName(c.full_name));
  }
  ownerRows() {
    const profiles = ["Victor Torreblanca", "Marcos Eduardo Torreblanca Franco"];
    return profiles.map((fullName) => {
      const loan = this.ownerLoans().find((item) => this.normalizeOwnerName(item.full_name) === this.normalizeOwnerName(fullName));
      return loan || { full_name: fullName, principal: 0, outstanding_principal: 0, status: "SIN PRÉSTAMO" };
    });
  }
  normalizeOwnerName(value: any) {
    return String(value || "").trim().toLowerCase().replace(/\s+/g, " ");
  }
  isOwnerName(value: any) {
    const normalized = this.normalizeOwnerName(value);
    return normalized === "victor torreblanca" || normalized === "marcos eduardo torreblanca franco";
  }
  createOwnerLoan() {
    if (this.ownerLoanForm.invalid || this.savingOwnerLoan()) return;
    this.savingOwnerLoan.set(true);
    LENDIX_ALERT.fire({ title: "Creando préstamo del propietario", text: "Interés 0% · guardando...", allowOutsideClick: false, didOpen: () => LENDIX_ALERT.showLoading() });
    const value = this.ownerLoanForm.getRawValue();
    this.http.post("/api/v1/loans", { ...value, termCount: 1, paymentFrequency: "MONTHLY", interestRate: 0, ratePeriod: "TOTAL", disbursementDate: new Date().toISOString().slice(0, 10), requestId: crypto.randomUUID() }).subscribe({
      next: () => { this.savingOwnerLoan.set(false); this.ownerLoanForm.reset({ customerId: "", principal: null as any, firstDueDate: new Date().toISOString().slice(0, 10) }); this.load(); LENDIX_ALERT.fire("Préstamo creado", "Se registró sin intereses y con abonos libres.", "success"); },
      error: (e) => { this.savingOwnerLoan.set(false); LENDIX_ALERT.fire("No se pudo guardar", e?.error?.message || "Revisa los datos.", "error"); },
    });
  }
  syncFirstDueDate() {
    const frequency = this.loanForm.controls.paymentFrequency.value;
    this.loanForm.patchValue({
      firstDueDate: this.calculateFirstDueDate(
        this.loanForm.controls.disbursementDate.value || new Date().toISOString().slice(0, 10),
        frequency,
      ),
    });
  }
  calculateFirstDueDate(baseDate: string, frequency: string) {
    const base = new Date(baseDate + "T12:00:00");
    if (frequency === "DAILY") base.setDate(base.getDate() + 1);
    else if (frequency === "WEEKLY") base.setDate(base.getDate() + 7);
    else if (frequency === "BIWEEKLY") base.setDate(base.getDate() + 14);
    else base.setMonth(base.getMonth() + 1);
    return base.toISOString().slice(0, 10);
  }
  loanSimulation() {
    return this.loanSimulationResult();
  }
  requestLoanSimulation() {
    if (this.loanSimulationTimer) clearTimeout(this.loanSimulationTimer);
    const requestId = ++this.loanSimulationRequest;
    const value = this.loanForm.getRawValue();
    const principal = Number(value.principal);
    const rate = Number(value.interestRate);
    const termCount = Number(value.termCount);
    if (!Number.isFinite(principal) || principal <= 0 || !Number.isFinite(rate) || rate < 0 || !Number.isInteger(termCount) || termCount < 1 || !value.firstDueDate) {
      this.loanSimulationResult.set(null);
      return;
    }
    this.loanSimulationLoading.set(true);
    this.loanSimulationTimer = setTimeout(() => {
      this.http.post<any>("/api/v1/loans/simulate", {
        principal,
        interestRate: rate,
        ratePeriod: value.ratePeriod,
        termCount,
        paymentFrequency: value.paymentFrequency,
        firstDueDate: value.firstDueDate,
      }).subscribe({
        next: (simulation) => {
          if (requestId !== this.loanSimulationRequest) return;
          this.loanSimulationResult.set(simulation);
          this.loanSimulationLoading.set(false);
        },
        error: () => {
          if (requestId !== this.loanSimulationRequest) return;
          this.loanSimulationResult.set(null);
          this.loanSimulationLoading.set(false);
        },
      });
    }, 300);
  }
  onPaymentLoanChange(id: string) {
    if (!id) {
      this.paymentForm.patchValue({ amount: null });
      return;
    }
    this.http.get<any[]>("/api/v1/loans/" + id + "/installments").subscribe({
      next: (rows) => {
        const row = rows.find((x: any) => x.status !== "PAID");
        if (row)
          this.paymentForm.patchValue({
            amount: Number(row.amount_due || 0) - Number(row.amount_paid || 0),
          });
      },
    });
  }
  createPayment() {
    if (this.paymentForm.invalid) return;
    const v = this.paymentForm.getRawValue();
    LENDIX_ALERT.fire({ title: "Guardando pago", allowOutsideClick: false, didOpen: () => LENDIX_ALERT.showLoading() });
    this.http.post<any>("/api/v1/loans/" + v.loanId + "/payments", {
      amount: Number(v.amount),
      paymentMethod: v.paymentMethod,
      paidAt: new Date().toISOString().slice(0, 10),
      requestId: crypto.randomUUID(),
    }).subscribe({
      next: () => {
        this.showPayment.set(false);
        this.paymentForm.reset({ loanId: "", amount: null as any, paymentMethod: "CASH" });
        this.loadPayments();
        this.loadCustomers();
        LENDIX_ALERT.fire("Pago registrado", "El pago se guardó correctamente.", "success");
      },
      error: (e) => LENDIX_ALERT.fire(
        "No se pudo registrar el pago",
        e?.error?.message || "Revisa el importe, la cuota seleccionada y la sesión activa.",
        "error",
      ),
    });
  }
  cancelLoan() {
    const loan = this.selectedLoan();
    if (!loan) return;
    LENDIX_ALERT.fire({
      title: "¿Cancelar préstamo?",
      text: "Se moverá al historial como cancelado.",
      icon: "warning",
      showCancelButton: true,
      confirmButtonText: "Sí, cancelar",
      cancelButtonText: "Volver",
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Cancelando",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http.post("/api/v1/loans/" + loan.id + "/cancel", {}).subscribe({
        next: () => {
          LENDIX_ALERT.fire(
            "Préstamo cancelado",
            "La operación fue movida al historial.",
            "success",
          );
          this.selectedLoan.set(null);
          this.load();
        },
        error: () =>
          LENDIX_ALERT.fire("Error", "No se pudo cancelar el préstamo.", "error"),
      });
    });
  }
  liquidateLoan() {
    const loan = this.selectedLoan();
    if (!loan) return;
    LENDIX_ALERT.fire({
      title: "¿Liquidar préstamo?",
      text: "Se recalculará el saldo y quedará cerrado.",
      icon: "warning",
      showCancelButton: true,
      confirmButtonText: "Sí, liquidar",
      cancelButtonText: "Cancelar",
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Procesando",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .post("/api/v1/loans/" + loan.id + "/early-settlement", {})
        .subscribe({
          next: () => {
            LENDIX_ALERT.fire(
              "Préstamo liquidado",
              "El préstamo quedó inactivo.",
              "success",
            );
            this.selectedLoan.set(null);
            this.load();
          },
          error: () =>
            LENDIX_ALERT.fire("Error", "No se pudo liquidar el préstamo.", "error"),
        });
    });
  }
  payInstallment(i: any) {
    const amount = Number(i.amount_due) - Number(i.amount_paid || 0);
    const loan = this.selectedLoan();
    LENDIX_ALERT.fire({
      title: "Registrar abono o adelanto",
      text: "Puedes pagar una parte o toda la cuota. El saldo restante quedará pendiente.",
      html:
        '<input id="swal-amount" class="swal2-input" type="number" min="0.01" step="0.01" value="' +
        amount +
        '"><select id="swal-method" class="swal2-select"><option value="CASH">Efectivo</option><option value="YAPE">Yape</option><option value="PLIN">Plin</option><option value="TRANSFER">Transferencia</option></select><input id="swal-date" class="swal2-input" type="date" value="' +
        new Date().toISOString().slice(0, 10) +
        '"><textarea id="swal-note" class="swal2-textarea" placeholder="Nota opcional: paga el viernes, inconveniente, etc."></textarea>',
      focusConfirm: false,
      preConfirm: () => {
        const value = Number(
          (document.getElementById("swal-amount") as HTMLInputElement).value,
        );
        const method = (
          document.getElementById("swal-method") as HTMLSelectElement
        ).value;
        if (!Number.isFinite(value) || value <= 0 || Math.round(value * 100) !== value * 100) {
          LENDIX_ALERT.showValidationMessage("Ingresa un monto positivo con hasta 2 decimales");
          return false;
        }
        return {
          amount: value,
          method,
          paidAt: (document.getElementById("swal-date") as HTMLInputElement)
            .value,
          note: (document.getElementById("swal-note") as HTMLTextAreaElement)
            .value,
        };
      },
      showCancelButton: true,
      confirmButtonText: "Registrar pago",
      cancelButtonText: "Cancelar",
      inputValidator: (value) =>
        !Number.isFinite(Number(value)) || Number(value) <= 0 || Math.round(Number(value) * 100) !== Number(value) * 100
          ? "Ingresa un monto positivo con hasta 2 decimales"
          : undefined,
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Guardando pago",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .post<any>("/api/v1/loans/" + loan.id + "/payments", {
          amount: Number(result.value.amount),
          paymentMethod: result.value.method,
          paidAt: result.value.paidAt,
          installmentId: i.id,
          notes: result.value.note,
          requestId: crypto.randomUUID(),
        })
        .subscribe({
          next: (payment) => {
            LENDIX_ALERT.close();
            i.status =
              Number(i.amount_paid || 0) + Number(result.value.amount) >=
              Number(i.amount_due)
                ? "PAID"
                : "PARTIAL";
            i.amount_paid =
              Number(i.amount_paid || 0) + Number(result.value.amount);
            this.load();
            this.loadPayments();
            this.showVoucher(payment, i, loan);
          },
          error: (e) =>
            LENDIX_ALERT.fire(
              "No se pudo registrar",
              this.apiErrorMessage(e) || "Revisa el monto, la cuota y la sesión activa.",
              "error",
            ),
        });
    });
  }
  paymentTiming(dueDate: string, paidAt: string) {
    const today =
      paidAt ||
      new Intl.DateTimeFormat("en-CA", { timeZone: "America/Lima" }).format(
        new Date(),
      );
    if (today < dueDate) return "ADELANTADO";
    if (today === dueDate) return "A TIEMPO";
    return "CON RETRASO";
  }
  showVoucher(payment: any, i: any, loanOverride?: any) {
    const loan = loanOverride || this.selectedLoan();
    if (!loan) {
      LENDIX_ALERT.fire("Pago registrado", "El pago se guardó correctamente.", "success");
      return;
    }
    const canvas = document.createElement("canvas");
    canvas.width = 1000;
    canvas.height = 700;
    const ctx = canvas.getContext("2d")!;
    ctx.fillStyle = "#f3faf8";
    ctx.fillRect(0, 0, 1000, 700);
    ctx.fillStyle = "#123744";
    ctx.fillRect(0, 0, 1000, 140);
    ctx.fillStyle = "#fff";
    ctx.font = "bold 44px Arial";
    ctx.fillText("LENDIX", 55, 88);
    ctx.fillStyle = "#123744";
    ctx.font = "bold 32px Arial";
    ctx.fillText("COMPROBANTE DE PAGO", 55, 220);
    ctx.font = "25px Arial";
    const createdAt = payment.created_at || payment.createdAt;
    const paidDate = payment.paid_at || payment.paidAt || "";
    const now = createdAt ? new Date(createdAt) : paidDate ? new Date(paidDate + "T12:00:00") : new Date();
    [
      "Cliente: " + loan.full_name,
      "Cuota: " + i.installment_number,
      "Importe pagado: " + this.money(payment.amount),
      "Medio de pago: " + (payment.payment_method || "Efectivo"),
      "Puntualidad: " +
        this.paymentTiming(i.due_date, payment.paid_at || payment.paidAt || ""),
      "Nota: " + (payment.notes || "Sin nota"),
      "Fecha: " + now.toLocaleDateString("es-PE"),
      "Hora: " + now.toLocaleTimeString("es-PE"),
    ].forEach((line, n) => ctx.fillText(line, 55, 295 + n * 52));
    ctx.fillStyle = "#327986";
    ctx.font = "bold 30px Arial";
    ctx.fillText("PAGO REGISTRADO", 665, 640);
    const image = canvas.toDataURL("image/png");
    LENDIX_ALERT.fire({
      title: "Voucher listo",
      html:
        '<img class="voucher-preview" src="' +
        image +
        '"><div class="voucher-actions"><button id="download-voucher" class="swal2-confirm swal2-styled">Descargar imagen</button><button id="copy-voucher" class="swal2-cancel swal2-styled">Copiar imagen</button></div>',
      showConfirmButton: false,
      showCloseButton: true,
      didOpen: () => {
        document
          .getElementById("download-voucher")
          ?.addEventListener("click", () => {
            const a = document.createElement("a");
            a.download = "voucher-lendix-" + i.installment_number + ".png";
            a.href = image;
            a.click();
          });
        document
          .getElementById("copy-voucher")
          ?.addEventListener("click", async () => {
            const blob = await (await fetch(image)).blob();
            await navigator.clipboard.write([
              new ClipboardItem({ "image/png": blob }),
            ]);
            LENDIX_ALERT.showValidationMessage("Imagen copiada");
          });
      },
    });
  }
  reprintPayment(i: any) {
    const loan = this.selectedLoan();
    this.http.get<any[]>("/api/v1/loans/" + loan.id + "/payments").subscribe({
      next: (payments) => {
        const payment = payments?.find(
          (p: any) => String(p.installment_id) === String(i.id),
        ) || { amount: i.amount_paid, payment_method: "CASH", notes: "" };
        this.showVoucher(payment, i);
      },
      error: () =>
        LENDIX_ALERT.fire("Error", "No se pudo recuperar el voucher.", "error"),
    });
  }
  money(v: any) {
    return `S/ ${Number(v || 0).toLocaleString("es-PE", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  }
  escapeHtml(value: any) {
    const text = String(value ?? "");
    return text.replace(/[&<>'"]/g, (character) => ({
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      "'": "&#39;",
      '"': "&quot;",
    }[character] || character));
  }
  loadCapital() {
    this.http
      .get<any[]>("/api/v1/capital-contributions")
      .subscribe({
        next: (d) => this.capitalContributions.set(d),
        error: () => {},
      });
    this.http
      .get<any[]>("/api/v1/capital-contributions/summary")
      .subscribe({ next: (d) => this.capitalSummary.set(d), error: () => {} });
  }
  loadExpenses() {
    this.http.get<any[]>("/api/v1/expenses").subscribe({
      next: (rows) => this.expenses.set(rows || []),
      error: () => this.expenses.set([]),
    });
  }
  loadCashClosing() {
    this.http.get<any>("/api/v1/cash/closing?date=" + encodeURIComponent(this.cashClosingDate())).subscribe({
      next: (summary) => {
        this.cashClosing.set(summary);
        this.cashClosingForm.patchValue({ actualBalance: summary.actualBalance ?? null });
      },
      error: () => this.cashClosing.set(null),
    });
  }
  saveCashClosing() {
    if (this.cashClosingForm.invalid || this.savingCashClosing()) return;
    this.savingCashClosing.set(true);
    this.http.post<any>("/api/v1/cash/closing", { closingDate: this.cashClosingDate(), ...this.cashClosingForm.getRawValue() }).subscribe({
      next: (saved) => {
        this.savingCashClosing.set(false);
        this.loadCashClosing();
        this.load();
        LENDIX_ALERT.fire("Caja cerrada", "Se guardó el cierre diario y su diferencia.", "success");
      },
      error: (e) => {
        this.savingCashClosing.set(false);
        LENDIX_ALERT.fire("No se pudo cerrar la caja", this.apiErrorMessage(e) || "Revisa el saldo real.", "error");
      },
    });
  }
  totalExpenses() {
    return this.expenses().reduce((sum, item) => sum + Number(item.amount || 0), 0);
  }
  createExpense() {
    if (this.expenseForm.invalid || this.savingExpense()) return;
    this.savingExpense.set(true);
    this.http.post("/api/v1/expenses", this.expenseForm.getRawValue()).subscribe({
      next: () => {
        this.savingExpense.set(false);
        this.showExpense.set(false);
        this.expenseForm.reset({ title: "", description: "", amount: null as any, expenseDate: new Date().toISOString().slice(0, 10) });
        this.loadExpenses();
        this.load();
        LENDIX_ALERT.fire({ icon: "success", title: "Gasto registrado", text: "Se descontó del saldo contable.", timer: 1800, showConfirmButton: false });
      },
      error: (e) => {
        this.savingExpense.set(false);
        LENDIX_ALERT.fire("No se pudo guardar", e?.error?.message || "Revisa los datos.", "error");
      },
    });
  }
  contributorLabel(value: any) {
    return value === "VICTOR"
      ? "Aporte de Victor"
      : value === "MARCOS" || value === "HERMANO"
        ? "Aporte de Marcos"
        : "Dinero general";
  }
  capitalTotal(contributor: string) {
    const row = this.capitalSummary().find(
      (x) => x.contributor === contributor,
    );
    return row?.contributed || 0;
  }
  createCapitalContribution() {
    if (this.capitalForm.invalid || this.savingCapital()) return;
    this.savingCapital.set(true);
    LENDIX_ALERT.fire({
      title: "Guardando aporte",
      allowOutsideClick: false,
      didOpen: () => LENDIX_ALERT.showLoading(),
    });
    this.http
      .post("/api/v1/capital-contributions", this.capitalForm.getRawValue())
      .subscribe({
        next: () => {
          this.savingCapital.set(false);
          this.showCapital.set(false);
          this.capitalForm.reset({
            contributor: "GENERAL",
            amount: null as any,
            contributionDate: new Date().toISOString().slice(0, 10),
            notes: "",
          });
          this.loadCapital();
          LENDIX_ALERT.fire({
            icon: "success",
            title: "Aporte registrado",
            timer: 1800,
            showConfirmButton: false,
          });
        },
        error: (e) => {
          this.savingCapital.set(false);
          LENDIX_ALERT.fire(
            "No se pudo guardar",
            e?.error?.message || "Revisa los datos.",
            "error",
          );
        },
      });
  }
  registerCapitalReturn(item: any) {
    const pending = Number(item.pending_amount || 0);
    if (pending <= 0) {
      LENDIX_ALERT.fire("Aporte saldado", "No queda saldo pendiente.", "info");
      return;
    }
    LENDIX_ALERT.fire({
      title: "Registrar devolución",
      html: `<p style="text-align:left">${this.contributorLabel(item.contributor)} · pendiente <b>${this.money(pending)}</b></p><input id="capital-return" class="swal2-input" type="number" min="1" max="${pending}" step="1" placeholder="Monto a devolver">`,
      showCancelButton: true,
      confirmButtonText: "Registrar",
      cancelButtonText: "Cancelar",
      preConfirm: () => {
        const amount = Number(
          (document.getElementById("capital-return") as HTMLInputElement).value,
        );
        if (!Number.isInteger(amount) || amount <= 0 || amount > pending) {
          LENDIX_ALERT.showValidationMessage(
            "Ingresa un monto entero dentro del saldo pendiente",
          );
          return false;
        }
        return { amount };
      },
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Guardando devolución",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http
        .post(`/api/v1/capital-contributions/${item.id}/return`, result.value)
        .subscribe({
          next: () => {
            this.loadCapital();
            LENDIX_ALERT.fire({
              icon: "success",
              title: "Devolución registrada",
              timer: 1600,
              showConfirmButton: false,
            });
          },
          error: (e) =>
            LENDIX_ALERT.fire(
              "No se pudo registrar",
              e?.error?.message || "Inténtalo nuevamente.",
              "error",
            ),
        });
    });
  }
  downloadSchedulePdf() {
    const loan = this.selectedLoan();
    if (!loan) return;
    LENDIX_ALERT.fire({
      title: "Generando cronograma",
      allowOutsideClick: false,
      didOpen: () => LENDIX_ALERT.showLoading(),
    });
    this.http
      .get(`/api/v1/loans/${loan.id}/schedule.pdf`, { responseType: "blob" })
      .subscribe({
        next: (blob) => {
          const a = document.createElement("a");
          a.href = URL.createObjectURL(blob);
          a.download = `cronograma-${loan.id}.pdf`;
          a.click();
          URL.revokeObjectURL(a.href);
          Swal.close();
        },
        error: () =>
          LENDIX_ALERT.fire(
            "Error",
            "No se pudo generar el PDF del cronograma.",
            "error",
          ),
      });
  }
  downloadScheduleImage() {
    const loan = this.selectedLoan();
    const rows = this.installments();
    if (!loan || !rows.length) return;
    const image = this.buildScheduleImage(loan, rows);
    LENDIX_ALERT.fire({
      title: "Cronograma listo",
      html:
        '<img class="voucher-preview" src="' +
        image +
        '"><div class="voucher-actions"><button id="download-schedule-image" class="swal2-confirm swal2-styled">Descargar imagen</button><button id="copy-schedule-image" class="swal2-cancel swal2-styled">Copiar imagen</button></div>',
      showConfirmButton: false,
      showCloseButton: true,
      didOpen: () => {
        document
          .getElementById("download-schedule-image")
          ?.addEventListener("click", () => {
            const a = document.createElement("a");
            a.download = "cronograma-" + loan.id + ".png";
            a.href = image;
            a.click();
          });
        document
          .getElementById("copy-schedule-image")
          ?.addEventListener("click", async () => {
            try {
              const blob = await (await fetch(image)).blob();
              await navigator.clipboard.write([
                new ClipboardItem({ "image/png": blob }),
              ]);
              LENDIX_ALERT.fire({
                icon: "success",
                title: "Imagen copiada",
                timer: 1200,
                showConfirmButton: false,
              });
            } catch (e) {
              LENDIX_ALERT.showValidationMessage(
                "No se pudo copiar; descarga la imagen",
              );
            }
          });
      },
    });
  }
  buildScheduleImage(loan: any, rows: any[]) {
    const canvas = document.createElement("canvas");
    canvas.width = 1400;
    canvas.height = 500 + rows.length * 70;
    const ctx = canvas.getContext("2d")!;
    const ink = "#123744",
      green = "#327986",
      muted = "#6c8589";
    ctx.fillStyle = "#f3faf8";
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = ink;
    ctx.fillRect(0, 0, canvas.width, 170);
    ctx.fillStyle = green;
    ctx.fillRect(54, 42, 52, 52);
    ctx.fillStyle = ink;
    ctx.font = "bold 38px Arial";
    ctx.fillText("L", 69, 80);
    ctx.fillStyle = "#fff";
    ctx.font = "bold 34px Arial";
    ctx.fillText("LENDIX", 128, 78);
    ctx.font = "18px Arial";
    ctx.fillText("Cronograma de pagos", 128, 108);
    ctx.font = "bold 26px Arial";
    ctx.fillText("CRONOGRAMA DE PAGOS", 54, 220);
    ctx.fillStyle = muted;
    ctx.font = "20px Arial";
    ctx.fillText(String(loan.full_name || ""), 54, 254);
    ctx.fillText("DNI: " + String(loan.dni || "—"), 850, 254);
    ctx.fillStyle = "#fff";
    ctx.fillRect(54, 275, 1292, 58);
    ctx.fillStyle = ink;
    ctx.font = "bold 17px Arial";
    ctx.fillText("MONTO PRESTADO", 78, 299);
    ctx.fillText("TOTAL A PAGAR", 350, 299);
    ctx.fillText("SALDO ACTUAL", 700, 299);
    ctx.font = "20px Arial";
    ctx.fillText(this.money(loan.principal), 78, 322);
    ctx.fillText(this.money(loan.total_due), 350, 322);
    ctx.fillText(this.money(loan.outstanding_principal), 700, 322);
    ctx.fillStyle = muted;
    ctx.font = "bold 16px Arial";
    ctx.fillText("CUOTA", 60, 370);
    ctx.fillText("VENCIMIENTO", 220, 370);
    ctx.fillText("IMPORTE", 570, 370);
    ctx.fillText("PAGADO", 790, 370);
    ctx.fillText("PENDIENTE", 1000, 370);
    rows.forEach((row, n) => {
      const y = 420 + n * 70,
        paid = Number(row.amount_paid || 0),
        due = Number(row.amount_due || 0);
      ctx.strokeStyle = "#d7ebe7";
      ctx.beginPath();
      ctx.moveTo(54, y - 30);
      ctx.lineTo(1346, y - 30);
      ctx.stroke();
      ctx.fillStyle = ink;
      ctx.font = "bold 18px Arial";
      ctx.fillText(String(row.installment_number), 60, y);
      ctx.font = "18px Arial";
      ctx.fillText(String(row.due_date), 220, y);
      ctx.fillText(this.money(due), 570, y);
      ctx.fillText(this.money(paid), 790, y);
      ctx.fillText(this.money(Math.max(0, due - paid)), 1000, y);
      ctx.fillStyle = row.status === "PAID" ? green : muted;
      ctx.font = "bold 16px Arial";
      ctx.fillText(
        row.status === "PAID"
          ? "PAGADO"
          : row.status === "PARTIAL"
            ? "PARCIAL"
            : "PENDIENTE",
        1180,
        y,
      );
    });
    const footerY = 390 + rows.length * 70;
    ctx.fillStyle = ink;
    ctx.fillRect(54, footerY, 1292, 76);
    ctx.fillStyle = "#fff";
    ctx.font = "bold 17px Arial";
    ctx.fillText("MÉTODOS DE PAGO", 78, footerY + 31);
    ctx.font = "18px Arial";
    ctx.fillText(
      "Yape / Plin: 930 574 584 · Victor Torreblanca",
      78,
      footerY + 57,
    );
    return canvas.toDataURL("image/png");
  }
  frequencyLabel(value: any) {
    return value === "WEEKLY"
      ? "Semanal"
      : value === "BIWEEKLY"
        ? "Quincenal"
        : value === "DAILY"
          ? "Diaria"
          : "Mensual";
  }
  editLoan() {
    const loan = this.selectedLoan();
    if (!loan) return;
    LENDIX_ALERT.fire({
      title: "Editar préstamo",
      html:
        '<select id="edit-frequency" class="swal2-select"><option value="WEEKLY">Semanal</option><option value="MONTHLY">Mensual</option><option value="DAILY">Diaria</option><option value="BIWEEKLY">Quincenal</option></select><select id="edit-term-count" class="swal2-select"><option value="1">1 cuota</option><option value="2">2 cuotas</option><option value="3">3 cuotas</option><option value="4">4 cuotas</option><option value="6">6 cuotas</option><option value="8">8 cuotas</option><option value="10">10 cuotas</option><option value="12">12 cuotas</option></select><select id="edit-rate-period" class="swal2-select"><option value="MONTHLY">Tasa por período</option><option value="TOTAL">Tasa total del préstamo (una vez)</option></select><label style="display:block;text-align:left;margin:14px 20px 4px;font-weight:600">Primera fecha de pago</label><input id="edit-first-due-date" type="date" class="swal2-input" style="width:calc(100% - 40px);margin:0 20px" />',
      didOpen: () => {
        const frequency = document.getElementById("edit-frequency") as HTMLSelectElement;
        frequency.value = loan.payment_frequency || "MONTHLY";
        (document.getElementById("edit-term-count") as HTMLSelectElement).value =
          String(loan.term_count || 1);
        (document.getElementById("edit-rate-period") as HTMLSelectElement).value =
          loan.rate_period || "MONTHLY";
        const firstDueDate = document.getElementById("edit-first-due-date") as HTMLInputElement;
        firstDueDate.value = loan.first_due_date || new Date().toISOString().slice(0, 10);
        frequency.addEventListener("change", () => {
          firstDueDate.value = this.calculateFirstDueDate(
            loan.disbursement_date || new Date().toISOString().slice(0, 10),
            frequency.value,
          );
        });
      },
      preConfirm: () => ({
        frequency: (document.getElementById("edit-frequency") as HTMLSelectElement).value,
        termCount: Number((document.getElementById("edit-term-count") as HTMLSelectElement).value),
        ratePeriod: (document.getElementById("edit-rate-period") as HTMLSelectElement).value,
        firstDueDate: (document.getElementById("edit-first-due-date") as HTMLInputElement).value,
      }),
      showConfirmButton: true,
      showCancelButton: true,
      confirmButtonText: "Guardar",
      cancelButtonText: "Cancelar",
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Actualizando préstamo",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      const payload = {
        principal: Number(loan.principal),
        interestRate: Number(loan.interest_rate || 30),
        ratePeriod: result.value.ratePeriod,
        termCount: result.value.termCount,
        paymentFrequency: result.value.frequency,
        firstDueDate: result.value.firstDueDate,
      };
      this.http.put("/api/v1/loans/" + loan.id, payload).subscribe({
        next: (updated) => {
          this.selectedLoan.set(updated);
          this.openLoan(updated);
          this.load();
          LENDIX_ALERT.fire({
            icon: "success",
            title: "Préstamo actualizado",
            timer: 1600,
            showConfirmButton: false,
          });
        },
        error: (e) => {
          const detail = typeof e?.error === "string" ? e.error : e?.error?.message || e?.message;
          LENDIX_ALERT.fire(
            "No se pudo editar",
            detail || `La actualización fue rechazada (HTTP ${e?.status || "desconocido"}).`,
            "error",
          );
        },
      });
    });
  }
  increasePrincipal() {
    const loan = this.selectedLoan();
    if (!loan) return;
    LENDIX_ALERT.fire({
      title: "Aumentar capital",
      html:
        `<p style="text-align:left;margin:0 20px 8px">Capital actual: <b>${this.money(loan.principal)}</b></p><p style="text-align:left;margin:0 20px 12px;color:#667085">El aumento se sumará al préstamo y se recalcularán las cuotas pendientes conservando los pagos ya registrados.</p><input id="increase-principal" class="swal2-input" type="number" min="1" step="1" placeholder="Monto adicional" />`,
      showCancelButton: true,
      confirmButtonText: "Recalcular préstamo",
      cancelButtonText: "Cancelar",
      preConfirm: () => {
        const value = Number((document.getElementById("increase-principal") as HTMLInputElement).value);
        if (!Number.isInteger(value) || value <= 0) {
          LENDIX_ALERT.showValidationMessage("Ingresa un monto entero mayor que 0");
          return false;
        }
        return { amount: value };
      },
    }).then((result) => {
      if (!result.isConfirmed) return;
      LENDIX_ALERT.fire({
        title: "Recalculando préstamo",
        text: "Actualizando capital, intereses y cuotas pendientes...",
        allowOutsideClick: false,
        didOpen: () => LENDIX_ALERT.showLoading(),
      });
      this.http.post<any>(`/api/v1/loans/${loan.id}/increase-principal`, result.value).subscribe({
        next: (updated) => {
          this.selectedLoan.set(updated);
          this.openLoan(updated);
          this.load();
          LENDIX_ALERT.fire({
            icon: "success",
            title: "Capital aumentado",
            text: `Nuevo capital: ${this.money(updated.principal)} · Total programado: ${this.money(updated.total_due)}`,
            confirmButtonText: "Entendido",
          });
        },
        error: (e) => LENDIX_ALERT.fire("No se pudo aumentar", e?.error?.message || "No se pudo recalcular el préstamo.", "error"),
      });
    });
  }
}
