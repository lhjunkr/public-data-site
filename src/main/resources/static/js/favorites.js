// 즐겨찾기 저장소 (12/23, D-035). 첫 화면(index.html)과 상세 페이지(templates/policy.html)가 같이 쓴다.
//
//  - 로그인하지 않으면 이 브라우저의 localStorage 에만 저장한다. 서버로 보내지 않고, 저장 횟수도 세지 않는다.
//  - 로그인하면(12/25, D-031) 서버 목록이 기준이고 이 저장본은 그 사본이다 → 아래 "서버와 맞추기".
//  - 정책 번호와 함께 저장할 때의 제목 · 분류 · 출처 · 접수 시작일 · 마감일을 적어 둔다(스냅샷).
//    목록 창을 열 때 서버에 정책을 하나씩 다시 묻지 않기 위해서다(상세 조회는 1분 30번 제한).
//    대신 저장한 뒤 바뀐 정보는 반영되지 않는다 → 목록 창에 안내하고, 최신 정보는 상세 페이지에서 본다.
//  - 저장된 값은 누구나(브라우저 개발자 도구로) 고칠 수 있다 → 읽을 때마다 모양을 다시 확인하고, 화면에는 textContent 로만 넣는다.
//  - 저장공간을 쓸 수 없는 브라우저(일부 사생활 보호 모드 · 용량 초과)에서는 조용히 실패하고 available() 이 false 다.
(function (global) {
  "use strict";

  const KEY = "chajaga.favorites.v1";
  const MAX = 200;
  const listeners = [];

  function text(value, max) {
    return typeof value === "string" && value.trim() !== "" ? value.trim().slice(0, max) : null;
  }

  function isoDate(value) {
    return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : null;
  }

  // 저장된 한 건의 모양을 확인한다. 틀리면 null (그 건은 버린다)
  function clean(item) {
    if (!item || typeof item !== "object") return null;
    const id = Number(item.id);
    if (!Number.isSafeInteger(id) || id <= 0) return null;
    return {
      id: id,
      title: text(item.title, 300) || "(제목 없음)",
      category: text(item.category, 200),
      source: text(item.source, 20),
      start: isoDate(item.start),
      end: isoDate(item.end),
      periodCheck: item.periodCheck === true,
      savedAt: typeof item.savedAt === "number" && isFinite(item.savedAt) ? item.savedAt : 0
    };
  }

  function read() {
    let raw = null;
    try {
      raw = global.localStorage.getItem(KEY);
    } catch (e) {
      return [];
    }
    if (!raw) return [];
    try {
      const data = JSON.parse(raw);
      const items = data && Array.isArray(data.items) ? data.items : [];
      const seen = new Set();
      const out = [];
      for (const item of items) {
        const c = clean(item);
        if (c && !seen.has(c.id)) {
          seen.add(c.id);
          out.push(c);
        }
      }
      return out.slice(0, MAX);
    } catch (e) {
      return [];   // 깨진 값은 빈 목록으로 본다(다음 저장 때 덮어쓴다)
    }
  }

  function write(items) {
    try {
      global.localStorage.setItem(KEY, JSON.stringify({ v: 1, items: items }));
      return true;
    } catch (e) {
      return false;
    }
  }

  function notify() {
    const items = read();
    for (const fn of listeners) {
      try { fn(items); } catch (e) { /* 한 곳의 오류가 다른 곳을 막지 않게 */ }
    }
  }

  // ---- 서버와 맞추기 (12/25, D-031 "12/25 추가") ------------------------------------------
  //  - 로그인 직후 한 번만 합친다: 이 브라우저 목록 ∪ 서버 목록 (POST /api/v1/me/favorites/merge, connect({merge: true}))
  //  - 그 밖에 로그인한 채로 페이지를 열면 서버 목록으로 이 저장본을 덮어쓴다 (GET /api/v1/me/favorites)
  //    → 매번 합치면 다른 기기에서 지운 것이 되살아난다.
  //  - 저장 · 해제는 먼저 저장본(화면)을 바꾸고 서버에 알린다. 서버가 거절하면 되돌리고 onError 로 알린다.
  //    401(로그인이 끊김: 배포 · 12시간 미사용)이면 되돌리지 않고 이 브라우저에만 둔다 → 다시 로그인하면 합쳐진다.
  //  - 로그아웃 · 탈퇴하면 이 저장본도 지운다 (disconnect(true)) → 공용 컴퓨터에서 다음 사람이 보지 않게.
  //  - 바꾸는 요청에는 로그인할 때 받은 CSRF 토큰을 헤더로 싣는다 (GET /api/v1/me 의 csrfHeader · csrfToken).
  let server = null;               // 로그인했을 때 { header, token }
  const errorListeners = [];
  const signedOutListeners = [];   // 서버가 401(로그인 끝남 · 다른 기기에서 탈퇴)이라고 할 때

  function signedOut() {
    for (const fn of signedOutListeners) {
      try { fn(); } catch (e) { /* 무시 */ }
    }
  }

  function reportError(message) {
    for (const fn of errorListeners) {
      try { fn(message); } catch (e) { /* 무시 */ }
    }
  }

  function request(method, path, body) {
    const headers = {};
    if (server) headers[server.header] = server.token;
    const options = { method: method, headers: headers, cache: "no-store" };
    if (body !== undefined) {
      headers["Content-Type"] = "application/json";
      options.body = JSON.stringify(body);
    }
    return global.fetch(path, options);
  }

  // 서버가 준 목록으로 저장본을 덮어쓴다. 서버 값도 같은 확인(clean)을 거친다
  function replaceAll(items) {
    const out = [];
    const seen = new Set();
    for (const item of Array.isArray(items) ? items : []) {
      const c = clean(item);
      if (c && !seen.has(c.id)) {
        seen.add(c.id);
        out.push(c);
      }
    }
    write(out.slice(0, MAX));
    notify();
  }

  function dropServer(message) {
    server = null;
    if (message) reportError(message);
  }

  function withoutItem(id) {
    write(read().filter(function (item) { return item.id !== id; }));
    notify();
  }

  function restoreItem(item) {
    const items = read().filter(function (i) { return i.id !== item.id; });
    items.unshift(item);
    write(items.slice(0, MAX));
    notify();
  }

  function syncAdd(item) {
    if (!server) return;
    request("PUT", "/api/v1/me/favorites/" + item.id).then(function (response) {
      if (response.ok) return;
      if (response.status === 401) {
        dropServer("로그인이 끊겨 이 브라우저에만 저장했습니다. 다시 로그인하면 합쳐집니다.");
        signedOut();
        return;
      }
      withoutItem(item.id);
      reportError(response.status === 409
        ? "즐겨찾기는 " + MAX + "개까지 저장할 수 있습니다."
        : "즐겨찾기를 저장하지 못했습니다. 잠시 후 다시 눌러 주세요.");
    }).catch(function () {
      withoutItem(item.id);
      reportError("서버에 연결할 수 없어 즐겨찾기를 저장하지 못했습니다.");
    });
  }

  function syncRemove(item) {
    if (!server) return;
    request("DELETE", "/api/v1/me/favorites/" + item.id).then(function (response) {
      if (response.ok) return;
      if (response.status === 401) {
        dropServer("로그인이 끊겨 이 브라우저에서만 지웠습니다. 다시 로그인하면 서버 목록과 합쳐집니다.");
        signedOut();
        return;
      }
      restoreItem(item);
      reportError("즐겨찾기를 지우지 못했습니다. 잠시 후 다시 눌러 주세요.");
    }).catch(function () {
      restoreItem(item);
      reportError("서버에 연결할 수 없어 즐겨찾기를 지우지 못했습니다.");
    });
  }

  const api = {
    MAX: MAX,

    // 저장공간을 쓸 수 있는지 (한 번 써 보고 지운다)
    available: function () {
      try {
        const probe = KEY + ".probe";
        global.localStorage.setItem(probe, "1");
        global.localStorage.removeItem(probe);
        return true;
      } catch (e) {
        return false;
      }
    },

    // 저장된 목록 (저장한 순서, 최근 것이 앞)
    list: read,

    has: function (id) {
      const n = Number(id);
      return read().some(function (item) { return item.id === n; });
    },

    // 성공하면 true. 상한(200개)이거나 저장공간 오류면 false
    add: function (snapshot) {
      const c = clean(Object.assign({}, snapshot, { savedAt: Date.now() }));
      if (!c) return false;
      const items = read().filter(function (item) { return item.id !== c.id; });
      if (items.length >= MAX) return false;
      items.unshift(c);
      const ok = write(items);
      notify();
      if (ok) syncAdd(c);
      return ok;
    },

    remove: function (id) {
      const n = Number(id);
      const before = read();
      const removed = before.find(function (item) { return item.id === n; }) || null;
      const ok = write(before.filter(function (item) { return item.id !== n; }));
      notify();
      if (ok && removed) syncRemove(removed);
      return ok;
    },

    // 누를 때마다 저장 ↔ 해제. 결과: true(저장됨) · false(해제됨) · null(저장 실패)
    toggle: function (snapshot) {
      if (api.has(snapshot.id)) {
        api.remove(snapshot.id);
        return false;
      }
      return api.add(snapshot) ? true : null;
    },

    // 목록이 바뀌면 부른다 (이 탭에서 바꿨을 때 + 다른 탭에서 바꿨을 때 + 서버 목록을 받았을 때)
    onChange: function (fn) {
      listeners.push(fn);
    },

    // 서버와 맞추다 실패했을 때 사람에게 보여 줄 글을 받는다
    onError: function (fn) {
      errorListeners.push(fn);
    },

    // 서버가 "로그인이 끝났다(401)"고 했을 때. 화면은 로그인 상태를 다시 읽어 버튼을 맞춘다
    onSignedOut: function (fn) {
      signedOutListeners.push(fn);
    },

    // 로그인했으면 서버와 맞춘다. session = { csrfHeader, csrfToken, merge }. 서버 목록을 받으면 true
    connect: function (session) {
      if (!session || !session.csrfHeader || !session.csrfToken) return Promise.resolve(false);
      server = { header: session.csrfHeader, token: session.csrfToken };
      const sent = session.merge
        ? request("POST", "/api/v1/me/favorites/merge", { policyIds: read().map(function (item) { return item.id; }) })
        : request("GET", "/api/v1/me/favorites");
      return sent.then(function (response) {
        if (response.status === 401) {
          // 로그인이 끝났거나 다른 기기에서 탈퇴했다. 이 저장본은 서버 목록의 사본이므로 지운다
          // (탈퇴한 계정의 목록이 이 브라우저에 남지 않게. 탈퇴가 아니면 서버에 그대로 있어 다시 로그인하면 불러온다)
          server = null;
          write([]);
          notify();
          reportError("로그인이 끝나 이 브라우저의 즐겨찾기 사본을 지웠습니다(다른 기기에서 탈퇴했을 수 있습니다). 다시 로그인하면 불러옵니다.");
          signedOut();
          return false;
        }
        if (!response.ok) throw new Error("status " + response.status);
        return response.json().then(function (data) {
          replaceAll(data && data.items);
          return true;
        });
      }).catch(function () {
        dropServer("서버의 즐겨찾기를 불러오지 못했습니다. 지금은 이 브라우저에만 저장됩니다.");
        return false;
      });
    },

    // 로그아웃 · 탈퇴. clearLocal 이면 이 브라우저의 저장본도 지운다
    disconnect: function (clearLocal) {
      server = null;
      if (clearLocal) {
        write([]);
        notify();
      }
    },

    // 지금 서버와 맞추고 있는가 (로그인 상태)
    connected: function () {
      return server !== null;
    },

    // 마감일 캘린더 파일 주소 (서버가 만든다, /p/{id}/deadline.ics)
    calendarUrl: function (id) {
      return "/p/" + encodeURIComponent(id) + "/deadline.ics";
    },

    // 구글 캘린더 "일정 만들기" 주소. 하루 종일 일정 = 마감일/다음 날. 마감일이 없으면 null
    googleCalendarUrl: function (item) {
      if (!item || !isoDate(item.end)) return null;
      const next = new Date(item.end + "T00:00:00Z");
      next.setUTCDate(next.getUTCDate() + 1);
      const dates = item.end.replace(/-/g, "") + "/" + next.toISOString().slice(0, 10).replace(/-/g, "");
      const params = new URLSearchParams({
        action: "TEMPLATE",
        text: "[마감] " + item.title,
        dates: dates,
        details: "찾아가에서 추가한 신청 마감일입니다. 마감 시각과 최종 자격은 신청처에서 확인하세요.\n"
          + global.location.origin + "/p/" + item.id
      });
      return "https://calendar.google.com/calendar/render?" + params.toString();
    }
  };

  // 다른 탭에서 저장 · 해제하면 이 탭의 별 · 목록도 맞춘다
  global.addEventListener("storage", function (event) {
    if (event.key === KEY || event.key === null) notify();
  });

  global.ChajagaFavorites = api;
})(window);
