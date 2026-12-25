import { isLand } from 'mappo';
import type { CloudHost } from './cloud-api';
import { countryFlag } from './flags';

type Point = [number, number, number];
const AUTO_ROTATION_SPEED = 0.000099;
const TILT_SIN = Math.sin(0.18);
const TILT_COS = Math.cos(0.18);

function sphere(lat: number, lon: number): Point {
  const a = lat * Math.PI / 180, b = lon * Math.PI / 180;
  return [Math.cos(a) * Math.sin(b), Math.sin(a), Math.cos(a) * Math.cos(b)];
}

export class HostGlobe {
  private readonly canvas = document.createElement('canvas');
  private readonly context: CanvasRenderingContext2D;
  private readonly points: Point[] = [];
  private readonly gridLines: Point[][] = [];
  private markers: { point: Point; button: HTMLButtonElement }[] = [];
  private readonly motion = matchMedia('(prefers-reduced-motion: reduce)');
  private angle = -1.5;
  private frame = 0;
  private last = 0;
  private active = false;
  private visible = false;
  private hovering = false;
  private focused = false;
  private dragging = false;
  private pointerX = 0;
  private size = 0;
  private readonly resize: ResizeObserver;
  private readonly style: CSSStyleDeclaration;

  constructor(private readonly root: HTMLElement, private readonly connect: (host: CloudHost) => void) {
    this.context = this.canvas.getContext('2d')!;
    this.canvas.setAttribute('aria-hidden', 'true');
    root.append(this.canvas);
    this.style = getComputedStyle(root);
    for (let lat = -60; lat <= 60; lat += 30) this.gridLines.push(Array.from({ length: 121 }, (_, i) => sphere(lat, i * 3 - 180)));
    for (let lon = -180; lon < 180; lon += 30) this.gridLines.push(Array.from({ length: 61 }, (_, i) => sphere(i * 3 - 90, lon)));
    // 复用 Mappo 的真实陆地掩码；一次预计算坐标，旋转时不再遍历地理数据。
    for (let lat = -82; lat <= 84; lat += 1.8) {
      const step = 1.8 / Math.max(0.2, Math.cos(lat * Math.PI / 180));
      for (let lon = -180; lon < 180; lon += step) if (isLand(lat, lon)) this.points.push(sphere(lat, lon));
    }
    this.resize = new ResizeObserver(() => {
      this.size = root.clientWidth;
      const scale = Math.min(devicePixelRatio, 2);
      this.canvas.width = this.canvas.height = Math.round(this.size * scale);
      this.context.setTransform(scale, 0, 0, scale, 0, 0);
      this.draw();
    });
    this.resize.observe(root);
    new IntersectionObserver(([entry]) => {
      this.visible = entry.isIntersecting;
      this.schedule();
    }).observe(root);
    new MutationObserver(() => this.draw()).observe(document.documentElement, { attributeFilter: ['data-theme'] });
    this.canvas.addEventListener('pointerdown', (event) => {
      this.dragging = true; this.pointerX = event.clientX; this.schedule();
      this.canvas.setPointerCapture(event.pointerId);
    });
    this.canvas.addEventListener('pointermove', (event) => {
      if (!this.dragging) return;
      this.angle += (event.clientX - this.pointerX) * 0.008;
      this.pointerX = event.clientX; this.draw();
    });
    const release = () => { this.dragging = false; this.schedule(); };
    this.canvas.addEventListener('pointerup', release);
    this.canvas.addEventListener('pointercancel', release);
    root.addEventListener('pointerenter', (event) => { this.hovering = event.pointerType === 'mouse'; this.schedule(); });
    root.addEventListener('pointerleave', () => { this.hovering = false; this.schedule(); });
    root.addEventListener('focusin', () => { this.focused = true; this.schedule(); });
    root.addEventListener('focusout', () => { this.focused = false; this.schedule(); });
    document.addEventListener('visibilitychange', () => this.schedule());
    this.motion.addEventListener('change', () => this.schedule());
  }

  setHosts(hosts: CloudHost[]): void {
    for (const marker of this.markers) marker.button.remove();
    this.markers = hosts.filter((host) => host.location).map((host) => {
      const location = host.location!;
      const button = document.createElement('button');
      button.type = 'button'; button.className = 'globe-marker';
      button.setAttribute('aria-label', `连接 ${host.name}，${location.city || location.country}`);
      const pin = document.createElement('span'); pin.className = 'globe-pin';
      const copy = document.createElement('span'); copy.className = 'globe-label';
      const name = document.createElement('strong'); name.textContent = host.name;
      const city = document.createElement('small'); city.append(countryFlag(location.countryCode), location.city || location.country);
      copy.append(name, city); button.append(pin, copy);
      button.addEventListener('click', () => this.connect(host));
      this.root.append(button);
      return { point: sphere(location.latitude, location.longitude), button };
    });
    this.draw();
  }

  setActive(active: boolean): void { this.active = active; this.schedule(); }
  setPaused(paused: boolean): void { this.active = !paused; this.schedule(); }

  private schedule(): void {
    cancelAnimationFrame(this.frame);
    this.last = 0;
    if (this.active && this.visible && !this.focused && !this.hovering && !this.dragging && !document.hidden && !this.motion.matches) {
      this.frame = requestAnimationFrame(this.tick);
    }
  }

  private readonly tick = (time: number): void => {
    if (this.last && time - this.last < 32) { this.frame = requestAnimationFrame(this.tick); return; }
    const delta = this.last ? Math.min(time - this.last, 100) : 0;
    this.last = time;
    this.angle += delta * AUTO_ROTATION_SPEED;
    this.draw();
    this.frame = requestAnimationFrame(this.tick);
  };

  private draw(): void {
    if (!this.size) return;
    const s = Math.sin(this.angle), c = Math.cos(this.angle);
    // The view angle is constant within a frame; reuse the projection scratch space.
    const projected: Point = [0, 0, 0];
    const project = ([x, y, z]: Point): Point => {
      const rz = z * c - x * s;
      projected[0] = x * c + z * s;
      projected[1] = y * TILT_COS - rz * TILT_SIN;
      projected[2] = y * TILT_SIN + rz * TILT_COS;
      return projected;
    };
    const ctx = this.context, size = this.size, center = size / 2, radius = size * 0.405;
    ctx.clearRect(0, 0, size, size);
    ctx.beginPath(); ctx.arc(center, center, radius, 0, Math.PI * 2);
    ctx.fillStyle = this.style.getPropertyValue('--home-surface').trim(); ctx.fill();
    ctx.strokeStyle = this.style.getPropertyValue('--home-line').trim(); ctx.lineWidth = 0.8; ctx.stroke();
    const drawLine = (points: Point[]) => {
      ctx.beginPath(); let started = false;
      for (const point of points) {
        const [x, y, z] = project(point);
        if (z < 0) { started = false; continue; }
        if (started) ctx.lineTo(center + x * radius, center - y * radius);
        else ctx.moveTo(center + x * radius, center - y * radius);
        started = true;
      }
      ctx.stroke();
    };
    ctx.globalAlpha = 0.7;
    for (const line of this.gridLines) drawLine(line);
    ctx.fillStyle = this.style.getPropertyValue('--home-accent').trim();
    for (const point of this.points) {
      const [x, y, z] = project(point);
      if (z < 0) continue;
      ctx.globalAlpha = 0.25 + z * 0.7;
      ctx.beginPath(); ctx.arc(center + x * radius, center - y * radius, (0.55 + z * 0.65) * size / 460, 0, Math.PI * 2); ctx.fill();
    }
    ctx.globalAlpha = 1;
    const occupied: { x: number; y: number }[] = [];
    for (const marker of this.markers) {
      const [x, y, z] = project(marker.point);
      const px = center + x * radius, py = center - y * radius;
      marker.button.hidden = z < 0.12;
      if (marker.button.hidden) continue;
      // 密集地区折叠文字而不是堆叠卡片；每台机器始终还可从左侧列表连接。
      const left = px > size / 2;
      marker.button.classList.toggle('label-left', left);
      const labelX = px + (left ? -77 : 77);
      const overlap = occupied.some((other) => Math.abs(other.x - labelX) < 124 && Math.abs(other.y - py) < 48);
      marker.button.classList.toggle('compact', overlap);
      if (!overlap) occupied.push({ x: labelX, y: py });
      marker.button.style.transform = `translate(${px}px, ${py}px)`;
      marker.button.style.zIndex = String(Math.round(z * 10));
    }
  }
}
