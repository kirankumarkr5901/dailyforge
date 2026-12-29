import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  OnDestroy,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { LucideAngularModule, Share2, X } from 'lucide-angular';

import { Wrapped, WrappedCard } from '../../core/fun/fun.types';
import { ToastService } from '../ui/df-toast/toast.service';
import { sharePicture, shareOrSave } from './share-picture';

const CARD_MS = 5000;

/**
 * Monthly Wrapped (fun idea 5): the month as full-screen story cards. Tap the right side
 * (or swipe left, or →) for the next card, the left side for the previous one; press and
 * hold to pause. Cards move on by themselves every few seconds.
 */
@Component({
  selector: 'df-wrapped-story',
  imports: [LucideAngularModule],
  templateUrl: './wrapped-story.component.html',
  styleUrl: './wrapped-story.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WrappedStoryComponent implements OnDestroy {
  readonly wrapped = input<Wrapped | null>(null);
  readonly closed = output<void>();

  protected readonly closeIcon = X;
  protected readonly index = signal(0);
  protected readonly paused = signal(false);
  /** The year's story ends on the numbers that can be shared. */
  protected readonly cards = computed<WrappedCard[]>(() => {
    const w = this.wrapped();
    const cards = w?.cards ?? [];
    return w?.share?.length ? [...cards, { key: 'share', eyebrow: 'To share', headline: w.title, detail: '' }] : cards;
  });
  protected readonly shareIcon = Share2;
  protected readonly sharing = signal(false);
  private readonly toasts = inject(ToastService);
  protected readonly card = computed(() => this.cards()[this.index()] ?? null);
  protected readonly last = computed(() => this.index() >= this.cards().length - 1);

  private readonly closeButton = viewChild<ElementRef<HTMLButtonElement>>('close');
  private timer: ReturnType<typeof setTimeout> | null = null;
  private touchX: number | null = null;

  constructor() {
    effect(() => {
      if (this.wrapped()) {
        this.index.set(0);
        queueMicrotask(() => this.closeButton()?.nativeElement.focus());
      }
    });
    effect(() => {
      this.index();
      this.paused();
      this.arm();
    });
  }

  ngOnDestroy(): void {
    this.clear();
  }

  protected next(): void {
    if (this.last()) {
      this.closed.emit();
    } else {
      this.index.update((i) => i + 1);
    }
  }

  protected prev(): void {
    this.index.update((i) => Math.max(0, i - 1));
  }

  protected async share(event: Event): Promise<void> {
    event.stopPropagation();
    const w = this.wrapped();
    if (!w?.share || this.sharing()) return;
    this.sharing.set(true);
    try {
      const name = `dailyforge-${w.month.slice(0, 4)}.png`;
      const done = await shareOrSave(await sharePicture(w.title, w.share), name, w.title);
      if (done === 'saved') this.toasts.show('Picture saved to your downloads.');
    } catch {
      this.toasts.show("Couldn't make the picture. Try again.", { tone: 'penalty' });
    } finally {
      this.sharing.set(false);
    }
  }

  protected onTap(event: MouseEvent): void {
    const target = event.currentTarget as HTMLElement;
    const x = event.clientX - target.getBoundingClientRect().left;
    if (x < target.clientWidth / 3) {
      this.prev();
    } else {
      this.next();
    }
  }

  protected onTouchStart(event: TouchEvent): void {
    this.touchX = event.touches[0]?.clientX ?? null;
    this.paused.set(true);
  }

  protected onTouchEnd(event: TouchEvent): void {
    this.paused.set(false);
    const start = this.touchX;
    this.touchX = null;
    const end = event.changedTouches[0]?.clientX;
    if (start !== null && end !== undefined && Math.abs(end - start) > 50) {
      event.preventDefault();
      if (end < start) {
        this.next();
      } else {
        this.prev();
      }
    }
  }

  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    if (!this.wrapped()) {
      return;
    }
    if (event.key === 'Escape') {
      this.closed.emit();
    } else if (event.key === 'ArrowRight') {
      this.next();
    } else if (event.key === 'ArrowLeft') {
      this.prev();
    }
  }

  private arm(): void {
    this.clear();
    if (!this.wrapped() || this.paused() || this.last()) {
      return;
    }
    this.timer = setTimeout(() => this.next(), CARD_MS);
  }

  private clear(): void {
    if (this.timer) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}
