import { Component, Injector, OnInit } from '@angular/core';
import { OdeComponent } from 'ngx-ode-core';
import { BundlesService } from 'ngx-ode-sijil';
import { SelectOption } from 'ngx-ode-ui';
import { NotifyService } from 'src/app/core/services/notify.service';
import { AvantageItem, AvantagesConfig, AvantagesWidgetService } from './avantages-widget.service';

/** Same limits as the app registry validator (AvantagesConfigValidator). */
export const AVANTAGES_MAX_ITEMS = 8;
export const AVANTAGES_MAX_TITLE_LENGTH = 100;
export const AVANTAGES_MAX_DESCRIPTION_LENGTH = 200;

/**
 * "Paramétrage spécifique" tab of the "Mes avantages" widget (super admins):
 * the link of its "see more" action and its benefits, for the whole platform
 * or one tenant, whatever the structure the widget screen is opened from.
 */
@Component({
  selector: 'ode-widget-avantages-parameters',
  templateUrl: './widget-avantages-parameters.component.html',
  styleUrls: ['./widget-avantages-parameters.component.scss'],
})
export class WidgetAvantagesParametersComponent extends OdeComponent implements OnInit {
  readonly maxItems = AVANTAGES_MAX_ITEMS;
  readonly maxTitleLength = AVANTAGES_MAX_TITLE_LENGTH;
  readonly maxDescriptionLength = AVANTAGES_MAX_DESCRIPTION_LENGTH;

  /** Selected scope: a tenant id, empty for the whole platform. */
  public scope = '';
  public scopeOptions: Array<SelectOption<string>> = [];
  public config: AvantagesConfig = { seeMoreUrl: '', items: [] };
  public isLoading = false;
  public isSaving = false;

  constructor(
    injector: Injector,
    private avantagesWidgetService: AvantagesWidgetService,
    private notify: NotifyService,
    private bundles: BundlesService,
  ) {
    super(injector);
  }

  ngOnInit(): void {
    this.avantagesWidgetService.getTenants().subscribe({
      next: (tenants) => {
        // Platforms without tenant only have the platform configuration
        this.scopeOptions = (tenants || []).length
          ? [
              { label: this.bundles.translate('services.widget.avantages.scope.platform'), value: '' },
              ...tenants.map((tenant) => ({ label: tenant.name, value: tenant.id })),
            ]
          : [];
        this.changeDetector.markForCheck();
      },
    });
    this.loadConfig();
  }

  onScopeChange(scope: string): void {
    this.scope = scope || '';
    this.loadConfig();
  }

  loadConfig(): void {
    this.isLoading = true;
    this.avantagesWidgetService.getAvantagesConfig(this.scope).subscribe({
      next: (config) => {
        this.config = {
          seeMoreUrl: config?.seeMoreUrl || '',
          items: (config?.items || []).map((item) => ({ ...item })),
        };
        this.isLoading = false;
        this.changeDetector.markForCheck();
      },
      error: (err) => {
        this.isLoading = false;
        this.notify.error('services.widget.avantages.load.error', 'services.widget.avantages.error.title', err);
        this.changeDetector.markForCheck();
      },
    });
  }

  addItem(): void {
    if (this.config.items.length >= this.maxItems) return;
    this.config.items = [...this.config.items, { title: '', description: '', url: '', image: '' }];
  }

  removeItem(index: number): void {
    this.config.items = this.config.items.filter((_, i) => i !== index);
  }

  moveItem(index: number, offset: -1 | 1): void {
    const target = index + offset;
    if (target < 0 || target >= this.config.items.length) return;
    const items = [...this.config.items];
    [items[index], items[target]] = [items[target], items[index]];
    this.config.items = items;
  }

  onImageUpload(item: AvantageItem, files: File[]): void {
    const file = files && files[0];
    if (!file) return;
    this.avantagesWidgetService.uploadImage(file).subscribe({
      next: (document) => {
        item.image = `/workspace/document/${document._id}`;
        this.changeDetector.markForCheck();
      },
      error: (err) =>
        this.notify.error('services.widget.avantages.image.upload.error', 'services.widget.avantages.error.title', err),
    });
  }

  onInvalidImage(message: string): void {
    this.notify.error('services.widget.avantages.image.error', 'services.widget.avantages.error.title', {
      message,
    });
  }

  removeImage(item: AvantageItem): void {
    item.image = '';
  }

  trackByIndex(index: number): number {
    return index;
  }

  save(): void {
    this.isSaving = true;
    this.avantagesWidgetService.saveAvantagesConfig(this.scope, this.config).subscribe({
      next: (config) => {
        this.config = { seeMoreUrl: config.seeMoreUrl || '', items: config.items || [] };
        this.isSaving = false;
        this.notify.success('services.widget.avantages.save.success', 'services.widget.avantages.save.title');
        this.changeDetector.markForCheck();
      },
      error: (err) => {
        this.isSaving = false;
        // The app registry answers the i18n key of the invalid field
        const key = err?.error?.error || 'services.widget.avantages.save.error';
        this.notify.error(key, 'services.widget.avantages.error.title', err);
        this.changeDetector.markForCheck();
      },
    });
  }
}
