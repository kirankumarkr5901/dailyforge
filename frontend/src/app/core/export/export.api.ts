import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { environment } from '../../../environments/environment';

/** File downloads from /export. */
@Injectable({ providedIn: 'root' })
export class ExportApi {
  private readonly http = inject(HttpClient);

  /**
   * Body, nutrition and training laid out for analysis (a "Read me" sheet, one row per
   * day, then the detail), saved as an Excel file.
   */
  async downloadAnalysis(today: string): Promise<void> {
    const file = await firstValueFrom(
      this.http.get(`${environment.apiBaseUrl}/export/analysis`, { responseType: 'blob' }),
    );
    saveBlob(file, `dailyforge-analysis-${today}.xlsx`);
  }
}

export function saveBlob(file: Blob, name: string): void {
  const url = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
