function showToast(message) {
  const toast = document.getElementById('toast');
  if (!toast) return;
  toast.textContent = message || 'Copied to clipboard!';
  toast.classList.add('show');
  setTimeout(() => {
    toast.classList.remove('show');
  }, 2000);
}

function copyTextFrom(elementId, btn) {
  const el = document.getElementById(elementId);
  if (!el) return;
  const text = el.innerText || el.textContent;
  
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(() => {
      showToast('Copied to clipboard!');
      if (btn) {
        const textSpan = btn.querySelector('.btn-text');
        if (textSpan) {
          const original = textSpan.textContent;
          textSpan.textContent = 'Copied!';
          setTimeout(() => { textSpan.textContent = original; }, 1500);
        }
      }
    }).catch(err => {
      fallbackCopy(text);
    });
  } else {
    fallbackCopy(text);
  }
}

function fallbackCopy(text) {
  const textarea = document.createElement('textarea');
  textarea.value = text;
  textarea.style.position = 'fixed';
  textarea.style.opacity = '0';
  document.body.appendChild(textarea);
  textarea.select();
  try {
    document.execCommand('copy');
    showToast('Copied to clipboard!');
  } catch (err) {
    console.error('Fallback copy failed', err);
  }
  document.body.removeChild(textarea);
}

function filterPlatform(platform, btn) {
  // Update active pill button
  if (btn && btn.parentElement) {
    btn.parentElement.querySelectorAll('.filter-pill').forEach(p => p.classList.remove('active'));
    btn.classList.add('active');
  }

  const resultsWrapper = document.querySelector('.results-wrapper');
  if (!resultsWrapper) return;

  const sections = resultsWrapper.querySelectorAll('[data-platform]');
  sections.forEach(sec => {
    const secPlatform = sec.getAttribute('data-platform');
    if (platform === 'all' || secPlatform === platform) {
      sec.style.display = '';
    } else {
      sec.style.display = 'none';
    }
  });

  // Adjust platform-grid layout if children are hidden
  const grid = resultsWrapper.querySelector('.platform-grid');
  if (grid) {
    const visibleChildren = Array.from(grid.querySelectorAll('[data-platform]')).filter(el => el.style.display !== 'none');
    if (visibleChildren.length === 0) {
      grid.style.display = 'none';
    } else if (visibleChildren.length === 1) {
      grid.style.display = 'block';
    } else {
      grid.style.display = 'grid';
    }
  }
}

function copyLinkedInBundle(postId, commentId, btn) {
  const postEl = document.getElementById(postId);
  const commentEl = document.getElementById(commentId);
  if (!postEl || !commentEl) return;

  const postText = (postEl.innerText || postEl.textContent || '').trim();
  const commentText = (commentEl.innerText || commentEl.textContent || '').trim();

  const bundle = `${postText}\n\n────────────────────────────\n💬 1ST COMMENT (Source Link):\n${commentText}`;

  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(bundle).then(() => {
      showToast('LinkedIn Post + 1st Comment copied!');
      if (btn) {
        const orig = btn.innerText;
        btn.innerText = '✓ Copied Bundle!';
        setTimeout(() => { btn.innerText = orig; }, 2000);
      }
    }).catch(() => fallbackCopy(bundle));
  } else {
    fallbackCopy(bundle);
  }
}

function copyTwitterThread(btn) {
  const threadCards = document.querySelectorAll('[id^="tw-thread-"]');
  if (!threadCards.length) return;

  const tweets = Array.from(threadCards).map((el, i) => {
    const text = (el.innerText || el.textContent || '').trim();
    return `${i + 1}/3\n${text}`;
  });

  const fullThread = tweets.join('\n\n---\n\n');

  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(fullThread).then(() => {
      showToast('Full 3-tweet thread copied!');
      if (btn) {
        const orig = btn.innerText;
        btn.innerText = '✓ Copied Thread!';
        setTimeout(() => { btn.innerText = orig; }, 2000);
      }
    }).catch(() => fallbackCopy(fullThread));
  } else {
    fallbackCopy(fullThread);
  }
}

function toggleSettingsPopover(e) {
  if (e) e.stopPropagation();
  const popover = document.getElementById('settings-popover');
  if (!popover) return;
  popover.classList.toggle('open');
}

document.addEventListener('click', function(e) {
  const popover = document.getElementById('settings-popover');
  const toggleBtn = document.getElementById('settings-toggle-btn');
  if (!popover || !popover.classList.contains('open')) return;
  if (!popover.contains(e.target) && (!toggleBtn || !toggleBtn.contains(e.target))) {
    popover.classList.remove('open');
  }
});

document.addEventListener('keydown', function(e) {
  if (e.key === 'Escape') {
    const popover = document.getElementById('settings-popover');
    if (popover) popover.classList.remove('open');
  }
});

function filterTableRows(tbodyId, query) {
  const tbody = document.getElementById(tbodyId);
  if (!tbody) return;
  const q = (query || '').toLowerCase().trim();
  const rows = tbody.querySelectorAll('tr');
  rows.forEach(row => {
    // If it's the empty message row, skip
    if (row.querySelector('td[colspan]')) return;
    const text = (row.innerText || row.textContent || '').toLowerCase();
    if (!q || text.includes(q)) {
      row.style.display = '';
    } else {
      row.style.display = 'none';
    }
  });
}
