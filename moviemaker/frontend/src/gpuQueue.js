// The AI service runs one GPU job at a time. Queue calls client-side too, so a click on
// "Speak" while a sprite is drawing waits its turn instead of piling up timed-out requests.
let tail = Promise.resolve();

export function enqueueGpu(job) {
  const run = tail.then(job, job);
  tail = run.catch(() => {});
  return run;
}
