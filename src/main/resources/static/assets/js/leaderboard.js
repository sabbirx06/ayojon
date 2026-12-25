/* F3 (Sabbir): the Leaderboard page. */
import { $, api, escapeHtml } from './shared.js';

const rankings = $('#leaderboard-rankings');
const status = $('#leaderboard-status');

// Goes up by one on every page change, so a late answer can be ignored.
let visitNumber = 0;

document.addEventListener('ayojon:viewchange', (event) => {
  visitNumber++;
  if (event.detail.view === 'leaderboard') loadLeaderboard();
});

async function loadLeaderboard() {
  const myVisit = visitNumber;
  rankings.replaceChildren();
  status.textContent = 'Loading rankings…';

  try {
    const users = await api('/api/attendance/leaderboard');
    if (myVisit !== visitNumber) return;
    status.textContent = users.length === 0 ? 'No rankings yet.' : '';
    rankings.innerHTML = rankingRows(users);
  } catch {
    if (myVisit !== visitNumber) return;
    status.textContent = 'Could not load rankings.';
  }
}

/** The server already sorts the users, so the row number is the rank. */
function rankingRows(users) {
  let rows = '';
  users.forEach((user, index) => {
    rows += `
      <tr>
        <td>${index + 1}</td>
        <th scope="row">${escapeHtml(user.name)}</th>
        <td>${user.points.toLocaleString('en-BD')}</td>
      </tr>`;
  });
  return rows;
}
