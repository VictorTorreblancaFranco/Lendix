import { CommonModule } from "@angular/common";
import { ChangeDetectionStrategy, Component, inject, signal } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { FormsModule } from "@angular/forms";
import Swal from "sweetalert2";
import { firstValueFrom } from "rxjs";

type MemberDraft = { customerId: string; full_name: string; dni: string; amount: number; weeklyDue: number; promoterCommission: number };

@Component({
  selector: "app-group-loans",
  standalone: true,
  imports: [CommonModule, FormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="module group-loans-module">
      <div class="heading"><div><small>GESTIÓN COLECTIVA</small><h1>Préstamos grupales</h1><p>Garantía solidaria, cuotas semanales y contratos individuales.</p><div class="status-legend"><span><i class="legend-dot draft"></i><b>Borrador</b> creado, pendiente de desembolso</span><span><i class="legend-dot disbursed"></i><b>En cobranza</b> dinero entregado, cuotas activas</span><span><i class="legend-dot closed"></i><b>Cerrado</b> cuotas terminadas</span><span><i class="legend-dot cancelled"></i><b>Cancelado</b> grupo anulado</span></div></div><div class="heading-actions"><button class="primary" (click)="showCreate.set(!showCreate())">＋ Nuevo grupo</button></div></div>
      <div *ngIf="showCreate()" class="panel group-create-panel">
        <h2>Crear grupo</h2><p class="muted">Los integrantes y la promotora se seleccionan desde la base general de Clientes. Un cliente puede pertenecer a varios grupos. Todos deben tener dirección registrada.</p>
        <div class="promoter-picker"><label>Seleccionar promotora desde Clientes<select [(ngModel)]="promoterCustomerId" (ngModelChange)="selectPromoter($event)"><option value="">Selecciona una cliente</option><option *ngFor="let c of customers()" [value]="c.id">{{c.full_name}} · {{c.phone}}</option></select></label><span *ngIf="draft.promoterName">Se guardará: <b>{{draft.promoterName}}</b> · {{draft.promoterPhone}}</span></div>
        <div class="group-quick-setup"><div><small>CONFIGURACIÓN RÁPIDA</small><b>10 personas · S/800 · 14 cuotas semanales</b><span>La cuota sugerida es {{money(suggestedWeeklyDue())}}: S/88 para ti y S/{{draft.promoterCommissionEnabled ? (draft.defaultCommission || 0) : 0}} para la encargada.</span></div><label>Monto por persona<input type="number" min="1" [(ngModel)]="draft.defaultAmount"></label><label>Cuota semanal<input type="number" min="1" [(ngModel)]="draft.defaultWeeklyDue"></label><label>¿Paga comisión?<select [(ngModel)]="draft.promoterCommissionEnabled" (ngModelChange)="togglePromoterCommission()"><option [ngValue]="true">Sí</option><option [ngValue]="false">No</option></select></label><label *ngIf="draft.promoterCommissionEnabled">Comisión encargada<select [(ngModel)]="draft.defaultCommission"><option [ngValue]="3">S/3</option><option [ngValue]="4">S/4</option><option [ngValue]="5">S/5</option></select></label><button class="secondary" type="button" (click)="applyStandardTerms()">Aplicar a todos</button></div>
        <div class="form-grid group-form"><label>Nombre del grupo<input [(ngModel)]="draft.name" placeholder="Ej. Grupo Los Olivos"></label><label>Persona que reunió al grupo<input [(ngModel)]="draft.promoterName" placeholder="Nombre de promotora/promotor"></label><label>Teléfono de promotora<input [(ngModel)]="draft.promoterPhone" placeholder="999999999"></label><label>Número de cuotas<input type="number" min="1" [(ngModel)]="draft.termCount"></label><label>Fecha de creación / desembolso<input type="date" [(ngModel)]="draft.startDate"><small>La primera cuota vencerá exactamente 7 días después.</small></label><label>Mora 1–3 días<input type="number" min="0" [(ngModel)]="draft.lateFee1To3"></label><label>Mora 4–5 días<input type="number" min="0" [(ngModel)]="draft.lateFee4To5"></label><label>Mora 6+ días<input type="number" min="0" [(ngModel)]="draft.lateFee6Plus"></label></div>
        <div class="member-picker member-picker-multiple"><div class="member-picker-head"><label>Agregar integrantes desde Clientes<input [(ngModel)]="customerSearch" placeholder="Buscar por nombre, DNI o teléfono"></label><span>{{selectedCustomerIds.length}} seleccionados</span></div><div class="customer-selection-list"><label *ngFor="let c of filteredGroupCustomers()"><input type="checkbox" [checked]="isCustomerSelected(c.id)" (change)="toggleCustomer(c.id)"><span><b>{{c.full_name}}</b><small>DNI {{c.dni}} · {{c.phone}}</small></span></label><p *ngIf="!filteredGroupCustomers().length">No hay clientes que coincidan con la búsqueda.</p></div><button class="secondary" type="button" (click)="addSelectedMembers()" [disabled]="!selectedCustomerIds.length">＋ Agregar seleccionados</button></div>
        <div class="table" *ngIf="draft.members.length"><div class="row head"><span>Integrante</span><span>Monto</span><span>Cuota semanal</span><span>Comisión promotora</span><span></span></div><div class="row" *ngFor="let m of draft.members; let i=index"><span><b>{{m.full_name}}</b><small>DNI {{m.dni}}</small></span><input type="number" min="1" [(ngModel)]="m.amount"><input type="number" min="1" [(ngModel)]="m.weeklyDue"><input type="number" min="0" [(ngModel)]="m.promoterCommission"><button class="icon-action" type="button" (click)="removeMember(i)">×</button></div></div>
        <div *ngIf="formError()" class="form-validation-error" role="alert">{{ formError() }}</div><div class="form-actions"><button class="secondary" (click)="showCreate.set(false)">Cancelar</button><button class="primary" [disabled]="saving()" (click)="createGroup()">{{saving() ? 'Guardando…' : 'Crear grupo'}}</button></div>
      </div>
      <section class="panel"><div class="customer-toolbar"><div><h2>Grupos registrados</h2><span>{{groups().length}} grupos</span></div><button class="secondary" (click)="loadGroups()">↻ Actualizar</button></div><div class="table group-table"><div class="row head"><span>Grupo</span><span>Integrantes</span><span>Desembolso</span><span>Cobrado</span><span>Estado</span><span>Acciones</span></div><div class="row" *ngFor="let g of groups()"><span><b>{{g.name || 'Grupo sin nombre'}}</b><small>{{g.code || 'Sin código'}} · {{g.promoter_name || 'Sin promotora'}}</small></span><span>{{g.member_count || 0}}</span><span>{{money(g.total_disbursed)}}</span><span>{{money(g.total_collected)}}</span><span class="status">{{groupStatus(g.status)}}</span><span class="customer-actions group-actions"><button class="icon-action view" title="Ver detalle" aria-label="Ver detalle" (click)="openGroup(g.id)">⌕</button><button class="icon-action pdf" title="Ver contratos PDF" aria-label="Ver contratos PDF" (click)="downloadContracts(g.id)">▣</button><button class="icon-action delete" title="Eliminar grupo" aria-label="Eliminar grupo" (click)="deleteGroup(g.id)">×</button></span></div><p *ngIf="!groups().length">Aún no hay préstamos grupales.</p></div></section>
      <div *ngIf="selected()" class="form-modal-backdrop" (click)="selected.set(null)"><section class="form-modal-card group-detail" (click)="$event.stopPropagation()"><div class="form-modal-head"><div><small>DETALLE DEL GRUPO</small><h2>{{selected().group.name}}</h2><p>{{selected().group.code}} · {{groupStatus(selected().group.status)}} · {{selected().group.term_count}} cuotas semanales</p></div><button class="modal-close" (click)="selected.set(null)">×</button></div><section class="pre-disbursement-banner" *ngIf="selected().group.status === 'DRAFT'"><div><small>GRUPO CREADO · PENDIENTE DE DESEMBOLSO</small><h3>Aún no se han entregado los préstamos</h3><p>Las cuotas estarán ocultas y no se podrán registrar pagos hasta confirmar el desembolso del grupo.</p></div><div class="pre-disbursement-actions"><button class="secondary" (click)="downloadContracts(selected().group.id)">{{contractsDownloaded(selected().group.id) ? "✓ Contratos descargados" : "Ver contratos individuales"}}</button><button class="primary" [disabled]="!readyForDisbursement()" (click)="disburse(selected().group.id)">Desembolsar y activar cuotas</button></div></section><div class="group-kpi-grid" *ngIf="selected().group.status !== 'DRAFT'"><div><small>INTEGRANTES</small><b>{{selected().members.length}}</b></div><div><small>RONDA ACTUAL</small><b>Cuota {{currentRound()}} / {{selected().group.term_count}}</b></div><div><small>COBRADO</small><b>{{money(totalCollected())}}</b></div><div><small>PRÓXIMA COBRANZA</small><b>{{nextDueDate() || '—'}}</b></div></div><section class="collection-board" *ngIf="selected().group.status !== 'DRAFT'"><div class="collection-board-head"><div><small>COBRANZA GRUPAL · CUOTA {{currentRound()}}</small><h3>Todos pagan la misma cuota</h3><p>La cuota {{currentRound() + 1}} se desbloquea cuando todos cierren esta ronda.</p></div><span class="collection-progress">{{paidInstallments()}}/{{totalInstallments()}} pagadas</span></div><div class="collection-grid"><article class="collection-card" *ngFor="let row of currentRoundRows()" [class.group-payment-paid]="row.installment.status === 'PAID'"><div><b>{{row.item.member.full_name}}</b><small>Cuota {{row.installment.installment_number}} · vence {{row.installment.due_date}}</small></div><strong>{{money(row.installment.amount_due + row.installment.late_fee)}}</strong><button *ngIf="row.installment.status !== 'PAID'" class="quick-pay-button" (click)="pay(selected().group.id,row.item.member.id,row.installment.id)">Registrar pago</button><button *ngIf="row.installment.status === 'PAID'" class="quick-pay-button group-paid-button" (click)="viewGroupPayment(row.item,row.installment)">✓ Pagada · Ver comprobante</button></article><p *ngIf="!currentRoundRows().length" class="empty-state">Esta ronda ya está cerrada para todos.</p></div><section class="completed-round-summary" *ngIf="currentRound() > 1 && completedRoundRows().length"><h3>Última cuota completada · Cuota {{currentRound() - 1}}</h3><div class="completed-round-list"><article *ngFor="let row of completedRoundRows()"><span><b>{{row.item.member.full_name}}</b><small>{{money(row.installment.amount_paid)}} · {{row.installment.paid_at || 'Pagada'}}</small></span><button class="secondary" (click)="viewGroupPayment(row.item,row.installment)">Ver comprobante</button></article></div></section><button class="secondary round-pay-all" *ngIf="currentWeekRows().length" (click)="payAll(selected().group.id)">Registrar cuota {{currentRound()}} completa</button></section><div class="detail-toggle"><button class="secondary" type="button" (click)="showMemberDetails.set(!showMemberDetails())">{{showMemberDetails() ? 'Ocultar detalle individual' : 'Ver documentos y calendario completo'}}</button></div><div class="group-member-card" *ngFor="let item of selected().members" [hidden]="!showMemberDetails()"><div class="group-member-head" (click)="activeMemberId = item.member.id"><div><b>{{item.member.full_name}}</b><small>DNI {{item.member.dni}} · {{item.member.phone}}</small><small>Yape: {{item.member.yape_phone || '—'}} · Plin: {{item.member.plin_phone || '—'}} · {{item.member.bank_name || 'Sin banco'}}</small></div><strong>{{money(item.member.amount)}}</strong></div><div class="document-checks" *ngIf="activeMemberId === item.member.id"><label><input type="checkbox" [checked]="item.member.dni_copy_received" (change)="toggleDocument(item.member, 'dni', $event)"> Copia DNI</label><label><input type="checkbox" [checked]="item.member.utility_copy_received" (change)="toggleDocument(item.member, 'utility', $event)"> Recibo agua/luz</label><label><input type="checkbox" [checked]="item.member.contract_signed" (change)="toggleDocument(item.member, 'signed', $event)"> Contrato firmado</label></div><div class="member-disbursement" *ngIf="activeMemberId === item.member.id"><span><b>{{item.member.disbursed ? 'Desembolsado' : 'Pendiente de desembolso'}}</b><small *ngIf="item.member.disbursed">{{item.member.disbursement_method}} · {{item.member.disbursement_reference || 'Sin referencia'}}</small></span><button class="action-button view" *ngIf="!item.member.disbursed" (click)="disburseMember(selected().group.id, item.member)">Marcar desembolso</button></div><div class="table compact" *ngIf="activeMemberId === item.member.id && selected().group.status !== 'DRAFT'"><div class="row head"><span>#</span><span>Vencimiento</span><span>Cuota</span><span>Estado</span><span>Acción</span></div><div class="row" *ngFor="let installment of item.installments"><span>{{installment.installment_number}}</span><span>{{installment.due_date}}</span><span>{{money(installment.amount_due + installment.late_fee)}}</span><span class="status" [class.late-status]="isOverdue(installment)">{{installment.status === 'PAID' ? 'Pagada' : isOverdue(installment) ? 'Vencida' : 'Pendiente'}}</span><button class="secondary" *ngIf="installment.status !== 'PAID' && canPayInstallment(installment)" (click)="pay(selected().group.id,item.member.id,installment.id)">Registrar pago{{isOverdue(installment) ? ' + mora' : ''}}</button><button class="secondary" *ngIf="installment.status === 'PAID'" (click)="viewGroupPayment(item,installment)">Ver comprobante</button><small class="locked-installment" *ngIf="installment.status !== 'PAID' && !canPayInstallment(installment)">Bloqueada hasta cerrar cuota {{currentRound()}}</small></div></div></div><div class="form-actions"><button class="secondary" (click)="downloadContracts(selected().group.id)">Ver contratos</button><button *ngIf="canDisburseGroup()" class="primary" (click)="disburse(selected().group.id)">Desembolsar grupo completo</button></div></section></div>
    </section>
  `,
})
export class GroupLoansComponent {
  private http = inject(HttpClient);
  groups = signal<any[]>([]); customers = signal<any[]>([]); selected = signal<any>(null); showCreate = signal(false); showMemberDetails = signal(false); saving = signal(false); formError = signal(""); customerSearch = ""; promoterCustomerId = ""; selectedCustomerIds: string[] = [];
  private downloadedContractGroups = new Set<string>(JSON.parse(localStorage.getItem("lendix.downloaded-contract-groups") || "[]"));
  private groupsRequest = 0;
  paymentMethod = "CASH";
  activeMemberId: string | null = null;
  draft: any = { name: "", promoterName: "", promoterPhone: "", termCount: 14, startDate: new Date().toISOString().slice(0, 10), lateFee1To3: 5, lateFee4To5: 10, lateFee6Plus: 15, defaultAmount: 800, defaultWeeklyDue: 91, defaultCommission: 3, promoterCommissionEnabled: true, members: [] as MemberDraft[] };
  constructor() { this.loadGroups(); this.http.get<any[]>("/api/v1/customers?includeInactive=false").subscribe({ next: c => this.customers.set(c) }); }
  loadGroups() {
    const requestId = ++this.groupsRequest;
    this.http.get<any[]>(`/api/v1/group-loans?refresh=${Date.now()}`, { headers: { "Cache-Control": "no-cache" } }).subscribe({
      next: data => { if (requestId === this.groupsRequest) this.groups.set(data); },
      error: () => Swal.fire({ title: "No se pudieron cargar los grupos", text: "Intenta actualizar nuevamente.", icon: "error", background: "#fbfcfb", color: "#123442", confirmButtonColor: "#327986" }),
    });
  }
  selectPromoter(id: string) { const customer = this.customers().find(c => String(c.id) === String(id)); if (!customer) { this.draft.promoterName = ""; this.draft.promoterPhone = ""; return; } this.draft.promoterName = customer.full_name; this.draft.promoterPhone = customer.phone || ""; }
  filteredGroupCustomers() { const q = this.customerSearch.trim().toLowerCase(); return this.customers().filter(c => !this.draft.members.some((m: MemberDraft) => m.customerId === c.id) && (!q || `${c.full_name} ${c.dni} ${c.phone}`.toLowerCase().includes(q))); }
  isCustomerSelected(id: string) { return this.selectedCustomerIds.includes(String(id)); }
  toggleCustomer(id: string) { const value = String(id); this.selectedCustomerIds = this.isCustomerSelected(value) ? this.selectedCustomerIds.filter(x => x !== value) : [...this.selectedCustomerIds, value]; }
  addSelectedMembers() { const additions = this.customers().filter(c => this.selectedCustomerIds.includes(String(c.id)) && !this.draft.members.some((m: MemberDraft) => m.customerId === c.id)).map(c => ({ customerId: c.id, full_name: c.full_name, dni: c.dni, amount: Number(this.draft.defaultAmount || 800), weeklyDue: Number(this.draft.defaultWeeklyDue || 91), promoterCommission: this.draft.promoterCommissionEnabled ? Number(this.draft.defaultCommission || 3) : 0 })); this.draft.members = [...this.draft.members, ...additions]; this.selectedCustomerIds = []; this.customerSearch = ""; }
  togglePromoterCommission() { if (!this.draft.promoterCommissionEnabled) this.draft.members = this.draft.members.map((m: MemberDraft) => ({ ...m, promoterCommission: 0 })); }
  applyStandardTerms() { this.draft.members = this.draft.members.map((m: MemberDraft) => ({ ...m, amount: Number(this.draft.defaultAmount || 800), weeklyDue: Number(this.draft.defaultWeeklyDue || 91), promoterCommission: this.draft.promoterCommissionEnabled ? Number(this.draft.defaultCommission || 3) : 0 })); }
  removeMember(index: number) { this.draft.members = this.draft.members.filter((_: MemberDraft, i: number) => i !== index); }
  createGroup() {
    const errors = this.validateDraft();
    if (errors.length) {
      this.formError.set(errors.join(" "));
      Swal.fire({ title: "Revisa los datos del grupo", html: errors.map(error => `• ${error}`).join("<br>"), icon: "warning", background: "#fbfcfb", color: "#123442", confirmButtonColor: "#327986" });
      return;
    }
    this.formError.set("");
    this.saving.set(true);
    const payload = { ...this.draft, members: this.draft.members.map((m: MemberDraft) => ({ customerId: m.customerId, amount: Number(m.amount), weeklyDue: Number(m.weeklyDue), promoterCommission: Number(m.promoterCommission) })) };
    this.http.post("/api/v1/group-loans", payload).subscribe({
      next: (created: any) => {
        this.saving.set(false);
        if (!created?.id) {
          const message = created?.message || 'El servidor no devolvió el identificador del grupo. No se mostró un registro falso.';
          this.formError.set(message);
          Swal.fire({ title: 'El grupo no se confirmó', text: message, icon: 'error', background: '#fbfcfb', color: '#123442', confirmButtonColor: '#327986' });
          return;
        }
        this.showCreate.set(false);
        this.resetDraft();
        this.loadGroups();
        Swal.fire({ icon: 'success', title: 'Grupo creado', text: `${created.code || 'El grupo'} ya aparece en la lista.`, timer: 1800, showConfirmButton: false });
      },
      error: (error) => { this.saving.set(false); const message = error?.error?.message || "Revisa los integrantes, sus direcciones y los importes."; this.formError.set(message); Swal.fire({ title: "No se pudo guardar el grupo", text: message, icon: "error", background: "#fbfcfb", color: "#123442", confirmButtonColor: "#327986" }); },
    });
  }
  private validateDraft(): string[] {
    const errors: string[] = [];
    if (!this.draft.name?.trim()) errors.push("Escribe el nombre del grupo.");
    if (!this.draft.promoterName?.trim()) errors.push("Selecciona la promotora o escribe su nombre.");
    if (!/^9\d{8}$/.test(String(this.draft.promoterPhone || ""))) errors.push("El celular de la promotora debe tener 9 dígitos y comenzar con 9.");
    if (!Number.isInteger(Number(this.draft.termCount)) || Number(this.draft.termCount) < 1 || Number(this.draft.termCount) > 365) errors.push("El número de cuotas debe estar entre 1 y 365.");
    if (!this.draft.startDate) errors.push("Selecciona la fecha de creación o desembolso.");
    if (Number(this.draft.lateFee1To3) < 0 || Number(this.draft.lateFee4To5) < 0 || Number(this.draft.lateFee6Plus) < 0) errors.push("Las moras no pueden ser negativas.");
    if (this.draft.members.length < 2) errors.push("Agrega al menos 2 integrantes.");
    const ids = new Set<string>();
    this.draft.members.forEach((member: MemberDraft, index: number) => {
      if (!member.customerId || ids.has(String(member.customerId))) errors.push(`El integrante ${index + 1} está repetido o no es válido.`);
      ids.add(String(member.customerId));
      if (!Number.isFinite(Number(member.amount)) || Number(member.amount) <= 0) errors.push(`El monto del integrante ${index + 1} debe ser mayor que cero.`);
      if (!Number.isFinite(Number(member.weeklyDue)) || Number(member.weeklyDue) <= 0) errors.push(`La cuota semanal del integrante ${index + 1} debe ser mayor que cero.`);
      if (!Number.isFinite(Number(member.promoterCommission)) || Number(member.promoterCommission) < 0) errors.push(`La comisión del integrante ${index + 1} no puede ser negativa.`);
    });
    return errors;
  }
  resetDraft() { this.draft = { ...this.draft, name: "", promoterName: "", promoterPhone: "", members: [] }; this.promoterCustomerId = ""; this.selectedCustomerIds = []; this.customerSearch = ""; }
  openGroup(id: string) { this.showMemberDetails.set(false); this.http.get<any>(`/api/v1/group-loans/${id}`).subscribe({ next: detail => { this.selected.set(detail); this.activeMemberId = detail.members?.[0]?.member?.id || null; } }); }
  toggleDocument(member: any, field: string, event: Event) { const checked = (event.target as HTMLInputElement).checked; const payload = { dniCopyReceived: field === 'dni' ? checked : !!member.dni_copy_received, utilityCopyReceived: field === 'utility' ? checked : !!member.utility_copy_received, contractSigned: field === 'signed' ? checked : !!member.contract_signed }; this.http.patch(`/api/v1/group-loans/${this.selected().group.id}/members/${member.id}/documents`, payload).subscribe({ next: updated => Object.assign(member, updated) }); }
  contractsDownloaded(id: string) { return this.downloadedContractGroups.has(String(id)); }
  readyForDisbursement() { const group = this.selected()?.group; const members = this.selected()?.members || []; return !!group && group.status === 'DRAFT' && this.contractsDownloaded(group.id) && members.length > 1 && members.every((item: any) => !item.member.disbursed); }
  canDisburseGroup() { return this.readyForDisbursement(); }
  async disburse(id: string) {
    const members = this.selected()?.members || [];
    const bankOptions = '<option value="INTERBANK">Interbank</option><option value="BCP">BCP</option><option value="BBVA">BBVA</option><option value="BANCO_FALABELLA">Banco Falabella</option><option value="SCOTIABANK">Scotiabank</option><option value="BIM">Bim</option>';
    const rows = members.map((item: any, index: number) => `<div style="display:grid;grid-template-columns:1fr 1fr;gap:8px;align-items:center;text-align:left;margin:10px 0;padding:10px;border:1px solid #dcebe8;border-radius:10px"><b>${item.member.full_name}</b><select id="member-disbursement-${index}" class="swal2-select" style="margin:0;width:100%"><option value="CASH">Efectivo</option><option value="YAPE">Yape</option><option value="PLIN">Plin</option>${bankOptions}</select></div>`).join('');
    const result = await Swal.fire({
      title: "Desembolso por persona",
      html: `<p style="text-align:left;margin:0 0 10px">Selecciona cómo entregarás el dinero a cada integrante. No necesitas registrar números de cuenta.</p><div style="max-height:360px;overflow:auto">${rows}</div>`,
      background: "#fbfcfb", color: "#123442", confirmButtonColor: "#327986", cancelButtonColor: "#7a8790",
      showCancelButton: true, confirmButtonText: "Confirmar desembolso", cancelButtonText: "Cancelar",
      preConfirm: () => ({ methods: members.map((_: any, index: number) => (document.getElementById(`member-disbursement-${index}`) as HTMLSelectElement).value) }),
    });
    if (!result.isConfirmed) return;
    try {
      const methods = result.value?.methods || [];
      if (methods.length !== members.length) throw new Error('No se pudieron leer todos los medios seleccionados. Vuelve a abrir el formulario.');
      for (let index = 0; index < members.length; index++) {
        const method = methods[index];
        try {
          await firstValueFrom(this.http.patch(`/api/v1/group-loans/${id}/members/${members[index].member.id}/disbursement`, { method, reference: null }));
        } catch (error: any) {
          const detail = typeof error?.error === 'string' ? error.error : error?.error?.message || error?.message;
          throw new Error(`${members[index].member.full_name}: ${detail || 'medio de desembolso rechazado'}`);
        }
      }
      await firstValueFrom(this.http.post(`/api/v1/group-loans/${id}/disburse`, { method: 'MIXED', reference: null }));
      this.openGroup(id); this.loadGroups();
      Swal.fire('Desembolso registrado', 'Cada integrante quedó registrado con su medio de entrega.', 'success');
    } catch (error: any) {
      const detail = typeof error?.error === 'string' ? error.error : error?.error?.message || error?.message;
      Swal.fire('No se pudo desembolsar', detail || 'Revisa los medios seleccionados e intenta nuevamente.', 'error');
    }
  }
  async choosePaymentDetails(title: string) {
    const result = await Swal.fire({ title, html: '<select id="group-payment-method" class="swal2-select"><option value="CASH">Efectivo</option><option value="YAPE">Yape</option><option value="PLIN">Plin</option><option value="TRANSFER">Transferencia bancaria</option></select><label style="display:block;text-align:left;margin:12px 20px 4px;font-weight:700">Fecha en que recibiste</label><input id="group-payment-date" class="swal2-input" type="date" value="' + new Date().toISOString().slice(0, 10) + '">', showCancelButton: true, confirmButtonText: 'Registrar pago', cancelButtonText: 'Cancelar', confirmButtonColor: '#327986', preConfirm: () => ({ method: (document.getElementById('group-payment-method') as HTMLSelectElement).value, paidAt: (document.getElementById('group-payment-date') as HTMLInputElement).value }) });
    return result.isConfirmed ? result.value : null;
  }
  async pay(groupId: string, memberId: string, installmentId: string) {
    const details = await this.choosePaymentDetails('¿Cómo recibiste este pago?');
    if (!details) return;
    const previousDetail = this.selected();
    const previousMember = previousDetail?.members?.find((item: any) => String(item.member.id) === String(memberId));
    const previousInstallment = previousMember?.installments?.find((item: any) => String(item.id) === String(installmentId));
    this.http.post<any>(`/api/v1/group-loans/${groupId}/members/${memberId}/installments/${installmentId}/pay`, { paymentMethod: details.method, paidAt: details.paidAt }).subscribe({
      next: (payment: any) => {
        this.http.get<any>(`/api/v1/group-loans/${groupId}?refresh=${Date.now()}`).subscribe({
          next: async (detail) => {
            this.selected.set(detail);
            this.loadGroups();
            const member = detail.members?.find((item: any) => String(item.member.id) === String(memberId));
            const installment = member?.installments?.find((item: any) => String(item.id) === String(installmentId)) || previousInstallment;
            const round = Number(previousInstallment?.installment_number || installment?.installment_number || 0);
            await this.showGroupPaymentImage(detail.group, member?.member || previousMember?.member, installment, payment, details);
            if (round && this.isRoundComplete(detail, round)) await this.showGroupRoundImage(detail, round, details.paidAt);
          },
          error: () => this.openGroup(groupId),
        });
      },
      error: error => Swal.fire('No se pudo registrar', this.groupErrorMessage(error), 'error'),
    });
  }
  async payAll(groupId: string) {
    const details = await this.choosePaymentDetails('¿Cómo recibiste los pagos del grupo?');
    if (!details) return;
    const round = this.currentRound();
    const confirm = await Swal.fire({ title: 'Marcar todas las cuotas', text: 'Se pagarán todas las cuotas pendientes y se calculará la mora de cada una.', icon: 'warning', showCancelButton: true, confirmButtonText: 'Sí, marcar todas', cancelButtonText: 'Cancelar', confirmButtonColor: '#327986' });
    if (!confirm.isConfirmed) return;
    this.http.post<any>(`/api/v1/group-loans/${groupId}/pay-all`, { paymentMethod: details.method, paidAt: details.paidAt }).subscribe({
      next: () => {
        this.http.get<any>(`/api/v1/group-loans/${groupId}?refresh=${Date.now()}`).subscribe({
          next: async (detail) => {
            this.selected.set(detail);
            this.loadGroups();
            await this.showGroupRoundImage(detail, round, details.paidAt);
          },
          error: () => this.openGroup(groupId),
        });
      },
      error: error => Swal.fire('No se pudo registrar', this.groupErrorMessage(error), 'error'),
    });
  }

  private isRoundComplete(detail: any, round: number) {
    const members = detail?.members || [];
    return members.length > 0 && members.every((item: any) => item.installments?.some((installment: any) => Number(installment.installment_number) === round && installment.status === 'PAID'));
  }

  private groupErrorMessage(error: any) {
    if (error?.status === 401) return 'Tu sesión terminó. Ingresa nuevamente.';
    if (error?.status === 403) return 'La sesión de seguridad expiró. Recarga la página e inténtalo nuevamente.';
    if (typeof error?.error === 'string' && error.error.trim() && error.error.toLowerCase() !== 'access denied') return error.error;
    if (error?.error?.message) return error.error.message;
    return 'No se pudo registrar el pago grupal. Revisa la cuota activa y vuelve a intentarlo.';
  }

  private async showGroupPaymentImage(group: any, member: any, installment: any, payment: any, details: any) {
    if (!group || !member || !installment) return;
    const canvas = document.createElement('canvas');
    canvas.width = 1100;
    canvas.height = 760;
    const ctx = canvas.getContext('2d')!;
    ctx.fillStyle = '#f3faf8'; ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = '#123744'; ctx.fillRect(0, 0, canvas.width, 150);
    ctx.fillStyle = '#fff'; ctx.font = 'bold 44px Arial'; ctx.fillText('LENDIX', 55, 88);
    ctx.fillStyle = '#123744'; ctx.font = 'bold 32px Arial'; ctx.fillText('COMPROBANTE DE PAGO GRUPAL', 55, 225);
    ctx.font = '24px Arial';
    [
      `Grupo: ${group.name || 'Sin nombre'} · ${group.code || ''}`,
      `Integrante: ${member.full_name || '—'}`,
      `DNI: ${member.dni || '—'}`,
      `Cuota: ${installment.installment_number} · Vencimiento: ${installment.due_date || '—'}`,
      `Importe pagado: ${this.money(payment?.total || installment.amount_paid || installment.amount_due)}`,
      `Medio de pago: ${details.method || 'Efectivo'}`,
      `Fecha de pago: ${details.paidAt || new Date().toISOString().slice(0, 10)}`,
    ].forEach((line, index) => ctx.fillText(line, 55, 300 + index * 52));
    ctx.fillStyle = '#327986'; ctx.font = 'bold 30px Arial'; ctx.fillText('PAGO REGISTRADO', 735, 695);
    await this.showImageActions('Comprobante individual listo', canvas.toDataURL('image/png'), `pago-grupal-${member.dni || 'integrante'}-cuota-${installment.installment_number}.png`);
  }

  viewGroupPayment(item: any, installment: any) {
    const group = this.selected()?.group;
    if (!group || !item?.member || !installment) return;
    this.showGroupPaymentImage(group, item.member, installment, { total: installment.amount_paid }, { method: installment.payment_method || 'Efectivo', paidAt: installment.paid_at });
  }

  private async showGroupRoundImage(detail: any, round: number, paidAt: string) {
    const group = detail?.group;
    const members = detail?.members || [];
    if (!group || !members.length) return;
    const canvas = document.createElement('canvas');
    canvas.width = 1300;
    canvas.height = Math.max(760, 420 + members.length * 62);
    const ctx = canvas.getContext('2d')!;
    ctx.fillStyle = '#f3faf8'; ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = '#123744'; ctx.fillRect(0, 0, canvas.width, 155);
    ctx.fillStyle = '#fff'; ctx.font = 'bold 44px Arial'; ctx.fillText('LENDIX', 55, 88);
    ctx.fillStyle = '#123744'; ctx.font = 'bold 32px Arial'; ctx.fillText('CUOTA GRUPAL COMPLETADA', 55, 225);
    ctx.font = '24px Arial';
    ctx.fillText(`Grupo: ${group.name || 'Sin nombre'} · ${group.code || ''}`, 55, 275);
    ctx.fillText(`Cuota ${round} de ${group.term_count || '—'} · Fecha: ${paidAt || new Date().toISOString().slice(0, 10)}`, 55, 315);
    ctx.font = 'bold 22px Arial'; ctx.fillText('INTEGRANTE', 70, 385); ctx.fillText('IMPORTE', 900, 385);
    ctx.font = '22px Arial';
    let total = 0;
    members.forEach((item: any, index: number) => {
      const installment = item.installments?.find((row: any) => Number(row.installment_number) === round);
      const amount = Number(installment?.amount_paid || installment?.amount_due || 0);
      total += amount;
      const y = 435 + index * 62;
      ctx.fillStyle = index % 2 ? '#ffffff' : '#e8f5f2'; ctx.fillRect(55, y - 32, 1190, 48);
      ctx.fillStyle = '#123744'; ctx.fillText(`${item.member.full_name} · DNI ${item.member.dni || '—'}`, 70, y);
      ctx.fillText(this.money(amount), 900, y);
    });
    const totalY = 465 + members.length * 62;
    ctx.fillStyle = '#327986'; ctx.font = 'bold 28px Arial'; ctx.fillText(`TOTAL COBRADO: ${this.money(total)}`, 70, totalY);
    ctx.fillText('TODOS CUMPLIERON', 900, totalY);
    await this.showImageActions(`Cuota ${round} completada`, canvas.toDataURL('image/png'), `grupo-${group.code || group.id}-cuota-${round}.png`);
  }

  private async showImageActions(title: string, image: string, filename: string) {
    await Swal.fire({
      title,
      html: `<img class="voucher-preview" src="${image}"><div class="voucher-actions"><button id="group-download-image" class="swal2-confirm swal2-styled">Descargar imagen</button><button id="group-copy-image" class="swal2-cancel swal2-styled">Copiar imagen</button></div>`,
      showConfirmButton: false,
      showCloseButton: true,
      didOpen: () => {
        document.getElementById('group-download-image')?.addEventListener('click', () => { const a = document.createElement('a'); a.download = filename; a.href = image; a.click(); });
        document.getElementById('group-copy-image')?.addEventListener('click', async () => {
          try {
            const blob = await (await fetch(image)).blob();
            await navigator.clipboard.write([new ClipboardItem({ 'image/png': blob })]);
            Swal.fire({ icon: 'success', title: 'Imagen copiada', timer: 1200, showConfirmButton: false });
          } catch { Swal.showValidationMessage('No se pudo copiar; descarga la imagen'); }
        });
      },
    });
  }
  async disburseMember(groupId: string, member: any) {
    const result = await Swal.fire({ title: `Desembolso de ${member.full_name}`, html: '<select id="member-disbursement-method" class="swal2-select"><option value="CASH">Efectivo</option><option value="YAPE">Yape</option><option value="PLIN">Plin</option><option value="BIM">BIM</option><option value="INTERBANK">Cuenta Interbank</option><option value="BCP">Cuenta BCP</option><option value="BBVA">Cuenta BBVA</option><option value="BANCO_FALABELLA">Cuenta Banco Falabella</option></select><input id="member-disbursement-reference" class="swal2-input" placeholder="Celular, cuenta, CCI o número de operación">', showCancelButton: true, confirmButtonText: 'Guardar desembolso', cancelButtonText: 'Cancelar', confirmButtonColor: '#327986', preConfirm: () => ({ method: (document.getElementById('member-disbursement-method') as HTMLSelectElement).value, reference: (document.getElementById('member-disbursement-reference') as HTMLInputElement).value.trim() }) });
    if (!result.isConfirmed) return;
    this.http.patch(`/api/v1/group-loans/${groupId}/members/${member.id}/disbursement`, result.value).subscribe({ next: () => this.openGroup(groupId), error: (error) => Swal.fire('No se pudo marcar', error?.error?.message || 'Revisa el destino y la referencia.', 'error') });
  }
  downloadContracts(id: string) { window.open(`/api/v1/group-loans/${id}/contracts`, '_blank'); this.downloadedContractGroups.add(String(id)); localStorage.setItem("lendix.downloaded-contract-groups", JSON.stringify([...this.downloadedContractGroups])); }
  currentRound() { const pending = (this.selected()?.members || []).flatMap((item: any) => (item.installments || []).filter((i: any) => i.status !== 'PAID').map((i: any) => Number(i.installment_number))); return pending.length ? Math.min(...pending) : Number(this.selected()?.group?.term_count || 0) + 1; }
  currentRoundRows() { const round = this.currentRound(); const members = this.selected()?.members || []; return members.map((item: any) => { const installment = (item.installments || []).find((i: any) => Number(i.installment_number) === round); return installment ? { item, installment } : null; }).filter(Boolean) as any[]; }
  completedRoundRows() { const round = Math.min(this.currentRound() - 1, Number(this.selected()?.group?.term_count || 1)); if (round < 1) return []; const members = this.selected()?.members || []; return members.map((item: any) => { const installment = (item.installments || []).find((i: any) => Number(i.installment_number) === round && i.status === 'PAID'); return installment ? { item, installment } : null; }).filter(Boolean) as any[]; }
  currentWeekRows() { return this.currentRoundRows().filter((row: any) => row.installment.status !== 'PAID'); }
  suggestedWeeklyDue() { return 88 + (this.draft.promoterCommissionEnabled ? Number(this.draft.defaultCommission || 0) : 0); }
  totalInstallments() { return (this.selected()?.members || []).reduce((sum: number, item: any) => sum + (item.installments?.length || 0), 0); }
  paidInstallments() { return (this.selected()?.members || []).reduce((sum: number, item: any) => sum + (item.installments || []).filter((i: any) => i.status === 'PAID').length, 0); }
  totalCollected() { return (this.selected()?.members || []).reduce((sum: number, item: any) => sum + Number(item.member?.collected || 0), 0); }
  nextDueDate() { return this.currentWeekRows().map((row: any) => row.installment.due_date).sort()[0] || ''; }
  canPayInstallment(installment: any) { return Number(installment?.installment_number) === this.currentRound(); }
  isOverdue(installment: any) { return installment.status !== 'PAID' && String(installment.due_date) < new Date().toISOString().slice(0, 10); }
  deleteGroup(id: string) { if (!window.confirm('Eliminar solo este grupo y sus cuotas grupales de prueba?')) return; this.http.delete(`/api/v1/group-loans/${id}`).subscribe({ next: () => { this.selected.set(null); this.loadGroups(); } }); }
  groupStatus(value: any) { const status = String(value || '').toUpperCase(); return status === 'DRAFT' || status === '400' ? 'Borrador' : status === 'DISBURSED' ? 'En cobranza' : status === 'CLOSED' ? 'Cerrado' : status === 'CANCELLED' ? 'Cancelado' : 'Borrador'; }
  money(value: any) { return `S/ ${Number(value || 0).toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
}
