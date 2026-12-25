/* F4 (Sabbir): sponsor vouchers.
     showVoucher        the "Claim Voucher" box on the event page
     showVoucherRewards the list of claimed codes on the Profile page */
import { $, api, escapeHtml } from './shared.js';

// These go up by one on every new request, so a late answer to an old request can be ignored.
let offerRequest = 0;
let rewardsRequest = 0;

// ==================== Event page ====================

export function hideVoucher() {
  offerRequest++;
  const box = $('#event-voucher-box');
  if (box) box.hidden = true;
}

/** demo: true when the voucher is opened on its own, without an event. */
export async function showVoucher({ demo = false } = {}) {
  const box = $('#event-voucher-box');
  if (!box) return;

  offerRequest++;
  const myRequest = offerRequest;
  const button = box.querySelector('button');
  const status = box.querySelector('[role="status"]');
  const description = box.querySelector('[data-voucher-description]');

  if (demo) {
    $('#event-detail-feedback').after(box);
  } else {
    $('#event-action-sidebar').insertBefore(box, $('#event-demo-note'));
  }

  box.hidden = false;
  button.disabled = true;
  button.textContent = 'Claim Voucher';
  button.onclick = null;
  description.textContent = '';
  status.textContent = 'Loading voucher…';

  let offer;
  try {
    offer = await api('/api/vouchers/demo');
  } catch (error) {
    if (myRequest !== offerRequest) return;
    status.textContent = error.status === 404 ? 'No voucher is available.' : error.message;
    return;
  }
  if (myRequest !== offerRequest) return;

  description.textContent = `${offer.sponsorName} · ${offer.discountPercent}% off · Demo offer`;
  if (offer.claimed) {
    showClaimed(button, status);
    return;
  }

  status.textContent = '';
  button.disabled = false;
  button.onclick = () => claimVoucher(button, status, myRequest);
}

function showClaimed(button, status) {
  button.disabled = true;
  button.textContent = '✔ Claimed';
  status.textContent = 'Find your code under Your rewards.';
}

async function claimVoucher(button, status, myRequest) {
  button.disabled = true;
  button.textContent = 'Claiming…';
  status.textContent = '';

  try {
    await api('/api/vouchers/demo/claim', { method: 'POST' });
    // Tells the Profile page to refresh its list of vouchers.
    document.dispatchEvent(new CustomEvent('ayojon:voucherclaimed'));
    if (myRequest !== offerRequest) return;
    showClaimed(button, status);
  } catch (error) {
    if (myRequest !== offerRequest) return;
    button.textContent = 'Claim Voucher';

    // Trying again cannot help if the user is logged out (401) or the voucher is gone (404).
    button.disabled = error.status === 401 || error.status === 404;
    status.textContent =
      error.status === 404 ? 'This voucher is no longer available.' : error.message;
  }
}

// ==================== Profile page ====================

export async function showVoucherRewards(user) {
  rewardsRequest++;
  const myRequest = rewardsRequest;
  const box = $('#profile-vouchers');
  if (!box) return;

  if (!user) {
    box.textContent = '';
    return;
  }

  box.textContent = 'Loading rewards…';
  try {
    const vouchers = await api('/api/vouchers/me');
    if (myRequest !== rewardsRequest) return;
    box.innerHTML = rewardsHtml(vouchers);
  } catch {
    if (myRequest !== rewardsRequest) return;
    box.textContent = 'Could not load your vouchers.';
  }
}

function rewardsHtml(vouchers) {
  if (vouchers.length === 0) return 'No vouchers claimed yet.';

  let rows = '';
  for (const voucher of vouchers) {
    rows += `
      <li>
        <code>${escapeHtml(voucher.promoCode)}</code> · ${Number(voucher.discountPercent)}% off · ${escapeHtml(voucher.sponsorName)}
      </li>`;
  }
  return `<ul>${rows}</ul>`;
}
