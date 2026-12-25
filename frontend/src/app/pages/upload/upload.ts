import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../api.service';
import { IngestResponse } from '../../models';

@Component({
  selector: 'app-upload',
  imports: [FormsModule, RouterLink],
  templateUrl: './upload.html',
  styleUrl: './upload.css',
})
export class UploadPage {
  private readonly api = inject(ApiService);

  readonly availableGroups = ['finance', 'employee'];
  readonly selectedGroups = signal<Set<string>>(new Set(['employee']));
  readonly selectedFile = signal<File | null>(null);
  readonly uploading = signal(false);
  readonly error = signal<string | null>(null);
  readonly result = signal<IngestResponse | null>(null);

  customGroup = '';

  onFileSelected(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0] ?? null;
    this.selectedFile.set(file);
    this.error.set(null);
    this.result.set(null);
  }

  toggleGroup(group: string) {
    this.selectedGroups.update((current) => {
      const next = new Set(current);
      if (next.has(group)) {
        next.delete(group);
      } else {
        next.add(group);
      }
      return next;
    });
  }

  addCustomGroup() {
    const name = this.customGroup.trim().toLowerCase();
    if (!name) return;
    if (!this.availableGroups.includes(name)) {
      this.availableGroups.push(name);
    }
    this.selectedGroups.update((current) => new Set(current).add(name));
    this.customGroup = '';
  }

  submit() {
    const file = this.selectedFile();
    const groups = Array.from(this.selectedGroups());
    if (!file) {
      this.error.set('Please select a PDF, DOCX, or TXT file.');
      return;
    }
    if (groups.length === 0) {
      this.error.set('Select at least one allowed group.');
      return;
    }

    this.uploading.set(true);
    this.error.set(null);
    this.result.set(null);

    this.api.uploadDocument(file, groups).subscribe({
      next: (res) => {
        this.uploading.set(false);
        this.result.set(res);
      },
      error: (err) => {
        this.uploading.set(false);
        const detail = err?.error?.detail ?? err?.error?.message;
        this.error.set(detail || 'Upload failed. Check file type and backend status.');
      },
    });
  }
}
