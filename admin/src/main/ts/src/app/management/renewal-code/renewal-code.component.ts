import { ChangeDetectionStrategy, Component, Injector, OnDestroy, OnInit } from '@angular/core';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { BundlesService } from 'ngx-ode-sijil';
import { SelectOption, SpinnerService } from 'ngx-ode-ui';
import { Config } from 'src/app/core/resolvers/Config';
import { NotifyService } from 'src/app/core/services/notify.service';
import { routing } from 'src/app/core/services/routing.service';
import { StructureModel } from 'src/app/core/store/models/structure.model';
import { RenewalCodeLevel, RenewalCodeService } from './renewal-code.service';

@Component({
    selector: 'ode-renewal-code',
    templateUrl: './renewal-code.component.html',
    styleUrls: ['./renewal-code.component.scss'],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class RenewalCodeComponent extends OdeComponent implements OnInit, OnDestroy {

    public structure: StructureModel;
    /** Structure levels kept by the mass-renewal-code-level config of the host */
    public levels: RenewalCodeLevel[] = [];
    public selectedLevels: { [name: string]: boolean } = {};
    public classOptions: SelectOption<string>[] = [];
    public selectedClassId: string = null;
    public showConfirmLightbox = false;
    /** Also list inactive accounts with their activation code in the PDF */
    public includeInactive = true;

    private allowedLevels: string[] = [];

    constructor(injector: Injector,
                private renewalCodeService: RenewalCodeService,
                private ns: NotifyService,
                private spinner: SpinnerService,
                private bundles: BundlesService) {
        super(injector);
    }

    ngOnInit(): void {
        super.ngOnInit();
        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data.config) {
                this.allowedLevels = (data.config as Config)['mass-renewal-code-level'] || [];
            }
            if (data.structure && data.structure !== this.structure) {
                this.structure = data.structure;
                this.loadLevels();
            }
        }));
    }

    loadLevels(): void {
        this.levels = [];
        this.selectedLevels = {};
        this.selectedClassId = null;
        this.classOptions = [];
        this.renewalCodeService.getLevels(this.structure.id).subscribe({
            next: (levels) => {
                this.levels = (levels || [])
                    .filter(level => this.allowedLevels.includes(level.name))
                    .sort((a, b) => a.name.localeCompare(b.name));
                this.levels.forEach(level => this.selectedLevels[level.name] = true);
                this.refreshClassOptions();
                this.changeDetector.markForCheck();
            },
            error: (err) => this.ns.error('management.renewal.code.levels.error', 'error', err)
        });
    }

    getSelectedLevels(): string[] {
        return this.levels.filter(level => this.selectedLevels[level.name]).map(level => level.name);
    }

    onLevelsChange(): void {
        this.refreshClassOptions();
        this.changeDetector.markForCheck();
    }

    canGenerate(): boolean {
        return this.getSelectedLevels().length > 0;
    }

    async generate(): Promise<void> {
        this.showConfirmLightbox = false;
        const levels = this.getSelectedLevels();
        const classId = this.selectedClassId || undefined;
        let result: { count: number };
        try {
            result = await this.spinner.perform('portal-content',
                this.renewalCodeService.generate(this.structure.id, levels, classId).toPromise());
        } catch (err) {
            this.ns.error('management.renewal.code.generate.error', 'error', err);
            return;
        }
        const generated = !!(result && result.count);
        if (!generated && !this.includeInactive) {
            this.ns.notify('management.renewal.code.generate.none', null, null, 'warning');
            return;
        }
        // massMailProcess returns the error payload instead of throwing
        const blob = await this.spinner.perform('portal-content',
            this.renewalCodeService.getPdf(this.structure.id, levels, classId, this.includeInactive));
        if (!(blob instanceof Blob) || blob.type !== 'application/pdf') {
            this.ns.error('management.renewal.code.pdf.error', 'error');
            return;
        }
        this.download(blob, this.bundles.translate('management.renewal.code.filename') + '.pdf');
        if (generated) {
            this.ns.success('management.renewal.code.generate.done');
        } else {
            this.ns.notify('management.renewal.code.generate.none.inactive', null, null, 'warning');
        }
        this.changeDetector.markForCheck();
    }

    private refreshClassOptions(): void {
        const classes = new Map<string, string>();
        this.levels
            .filter(level => this.selectedLevels[level.name])
            .forEach(level => (level.classes || []).forEach(c => classes.set(c.id, c.name)));
        // the placeholder entry stands for "all classes"
        this.classOptions = Array.from(classes.entries())
            .sort((a, b) => a[1].localeCompare(b[1]))
            .map(([id, name]) => ({ value: id, label: name }));
        if (this.selectedClassId && !classes.has(this.selectedClassId)) {
            this.selectedClassId = null;
        }
    }

    private download(blob: Blob, filename: string): void {
        const url = window.URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = filename;
        anchor.style.display = 'none';
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
        window.URL.revokeObjectURL(url);
    }
}
