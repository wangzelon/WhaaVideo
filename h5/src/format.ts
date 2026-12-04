export function formatInstant(value: string): string {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return value;
  const two = (number: number) => String(number).padStart(2, "0");
  return `${parsed.getFullYear()}-${two(parsed.getMonth() + 1)}-${two(parsed.getDate())} ${two(parsed.getHours())}:${two(parsed.getMinutes())}`;
}

export function formatClock(totalSeconds: number): string {
  const total = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = String(total % 60).padStart(2, "0");
  if (hours > 0) return `${hours}:${String(minutes).padStart(2, "0")}:${seconds}`;
  return `${minutes}:${seconds}`;
}

export function speedLabel(speed: number): string {
  return speed === 1 ? "1x" : `${String(speed).replace(/\.0$/, "")}x`;
}

export function cycleLabel(cycleMinutes: number): string {
  if (cycleMinutes <= 0) return "周期：不重复";
  const hours = cycleMinutes / 60;
  const text = Number.isInteger(hours) ? String(hours) : hours.toFixed(1);
  return `周期：每 ${text} 小时`;
}
