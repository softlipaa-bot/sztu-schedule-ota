<script setup lang="ts">
defineProps<{ name: string; size?: number }>();
const paths: Record<string, string> = {
  today: "M3 10 11 3.5Q12 2.7 13 3.5L21 10V19a2 2 0 0 1-2 2h-4.5v-6.2a1 1 0 0 0-1-1h-3a1 1 0 0 0-1 1V21H5a2 2 0 0 1-2-2Z",
  schedule: "M6 4.5h12q3 0 3 3V18q0 3-3 3H6q-3 0-3-3V7.5q0-3 3-3ZM8 2.5v4M16 2.5v4M3 10h18M8 14h2m4 0h2M8 17h2",
  attendance: "M8.5 4.5H6a2 2 0 0 0-2 2V19a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V6.5a2 2 0 0 0-2-2h-2.5M10 2.5h4q1.5 0 1.5 1.5v1q0 1.5-1.5 1.5h-4Q8.5 6.5 8.5 5V4Q8.5 2.5 10 2.5ZM8.5 13.5 11 16l5-5",
  grades: "M4 19V5a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2ZM8 16v-3m4 3v-6m4 6V7",
  exams: "M18 11V5q0-2-2-2H6Q4 3 4 5v14q0 2 2 2h8M8 8h6m-6 4h3m-3 4h1M13 17.5l5.8-5.8q.8-.8 1.6 0l.9.9q.8.8 0 1.6L15.5 20 12 21z",
  pin: "M19.5 10c0 5.3-7.5 11.3-7.5 11.3S4.5 15.3 4.5 10a7.5 7.5 0 1 1 15 0ZM14.6 10a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0Z",
  time: "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM12 7v5l3.5 2",
  next: "M9 5.5 15.5 12 9 18.5",
  back: "M15 5 8 12l7 7",
  down: "M6.5 9 12 14.5 17.5 9",
  check: "M5 12.5 10 17 19 7",
  ok: "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM8 12l2.7 2.8 5.6-6",
  alert: "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM12 7.5v5M12 16h.01",
  search: "M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0ZM16 16l5 5",
  refresh: "M20.5 9a8.8 8.8 0 0 0-15.2-3L3 9m0-5v5h5m-4.5 6a8.8 8.8 0 0 0 15.2 3l2.3-3m0 5v-5h-5",
  hide: "M3 3l18 18m-10-10a2 2 0 0 0 2 2M5.6 6.7A17 17 0 0 0 2 12s3.5 7 10 7q2.5 0 4.3-1M9.5 5.4 12 5c6.5 0 10 7 10 7l-2.1 3.2",
  eye: "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7ZM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z",
  filter: "M3 7h5m4 0h9M3 17h9m4 0h5M12 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm4 10a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z",
  close: "M6 6l12 12M6 18 18 6",
  book: "M12 6C9 4 6 4 2.5 4v14c3.5 0 6.5 0 9.5 2 3-2 6-2 9.5-2V4C18 4 15 4 12 6v14",
};
</script>

<template>
  <svg :width="size || 22" :height="size || 22" viewBox="0 0 24 24" fill="none"
    stroke="currentColor" stroke-width="1.85" stroke-linejoin="round" stroke-linecap="round" aria-hidden="true">
    <path :d="paths[name]" />
  </svg>
</template>
