import React, { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { ApiError, api, type ServiceMemory, type ServiceConversation } from "../../shared/api";
import type {
  MembershipStatus,
  SmsProof,
  UserProfile,
  Balance,
  BalanceTransaction,
  AfterSalePolicy,
  Cart,
  CartItem,
  CurrentAccount,
  CustomerServicePageContext,
  CustomerServiceResponse,
  FaqEntry,
  ShopOrder,
  ShopProduct
} from "../../shared/types";
import "./styles.css";

type Route =
  | { name: "login" }
  | { name: "register" }
  | { name: "profile" }
  | { name: "home" }
  | { name: "product"; productId: number }
  | { name: "cart" }
  | { name: "checkout" }
  | { name: "pay"; orderNo: string }
  | { name: "orders" }
  | { name: "order"; orderNo: string }
  | { name: "balance" }
  | { name: "policies" };

type Toast = { tone: "ok" | "error"; text: string } | null;
type CsMessage = {
  from: "user" | "agent" | "system";
  text: string;
  contextTag?: string;
  response?: CustomerServiceResponse;
};

const money = (value?: number | null) => `¥${Number(value ?? 0).toFixed(2)}`;
const time = (value?: string | null) => (value ? value.replace("T", " ").slice(0, 16) : "-");
const memberLevelLabels: Record<string, string> = {
  normal: "普通会员",
  silver: "银卡会员",
  gold: "金卡会员"
};
const memberLevelText = (value?: string | null) => memberLevelLabels[value?.trim().toLowerCase() ?? ""] ?? "暂无会员等级";

const statusText: Record<string, string> = {
  PENDING_PAYMENT: "待支付",
  PAID_PENDING_SHIPMENT: "待发货",
  PENDING_SHIPMENT: "待发货",
  SHIPPED: "已发货",
  DELIVERED: "已签收",
  CANCELED: "已取消",
  PAID: "已支付",
  UNPAID: "未支付",
  REFUNDED: "已退款"
};

function parseRoute(): Route {
  const path = window.location.pathname.replace(/^\/shop/, "") || "/";
  if (path === "/login") return { name: "login" };
  if (path === "/profile") return { name: "profile" };
  if (path === "/register") return { name: "register" };
  if (path.startsWith("/products/")) return { name: "product", productId: Number(path.split("/")[2]) };
  if (path === "/cart") return { name: "cart" };
  if (path === "/checkout") return { name: "checkout" };
  if (path.startsWith("/pay/")) return { name: "pay", orderNo: decodeURIComponent(path.split("/")[2]) };
  if (path === "/orders") return { name: "orders" };
  if (path.startsWith("/orders/")) return { name: "order", orderNo: decodeURIComponent(path.split("/")[2]) };
  if (path === "/balance") return { name: "balance" };
  if (path === "/policies") return { name: "policies" };
  return { name: "home" };
}

function App() {
  const [route, setRoute] = useState<Route>(parseRoute);
  const [account, setAccount] = useState<CurrentAccount | null>(null);
  const [authChecked, setAuthChecked] = useState(false);
  const [loginUsername, setLoginUsername] = useState("zhangsan");
  const [toast, setToast] = useState<Toast>(null);
  const [cartCount, setCartCount] = useState(0);
  const [csOpen, setCsOpen] = useState(false);
  const [csContext, setCsContext] = useState<CustomerServicePageContext>({ type: "HOME" });
  const isAccountPage = route.name === "login" || route.name === "register";

  const go = useCallback((to: string) => {
    window.history.pushState(null, "", to);
    setRoute(parseRoute());
  }, []);

  const notify = useCallback((tone: "ok" | "error", text: string) => {
    setToast({ tone, text });
    window.setTimeout(() => setToast(null), 2600);
  }, []);

  const handleError = useCallback((error: unknown) => {
    if (error instanceof ApiError) {
      if (error.status === 401) {
        setAccount(null);
        go("/login");
        return "请先登录拾光商城";
      }
      if (error.status === 403) return "当前账号无权访问用户商城";
      return error.message;
    }
    return "网络异常，请稍后再试";
  }, [go]);

  const refreshCartCount = useCallback(async () => {
    if (!account || account.role !== "USER") return;
    try {
      const cart = await api.cart();
      setCartCount(cart.items.reduce((sum, item) => sum + item.quantity, 0));
    } catch {
      setCartCount(0);
    }
  }, [account]);

  useEffect(() => {
    const listener = () => setRoute(parseRoute());
    window.addEventListener("popstate", listener);
    return () => window.removeEventListener("popstate", listener);
  }, []);

  useEffect(() => {
    api.me()
      .then(setAccount)
      .catch(() => setAccount(null))
      .finally(() => setAuthChecked(true));
  }, []);

  useEffect(() => {
    if (!authChecked) return;
    if (account?.role !== "USER" && !isAccountPage) go("/login");
    if (account?.role === "USER" && isAccountPage) go("/");
  }, [account, authChecked, go, isAccountPage]);

  useEffect(() => {
    void refreshCartCount();
  }, [refreshCartCount]);

  const openService = (context: CustomerServicePageContext) => {
    setCsContext(context);
    setCsOpen(true);
  };

  if (!authChecked) return <ShellSkeleton />;

  return (
    <div className={csOpen && !isAccountPage && account?.role === "USER" ? "app-shell service-open" : "app-shell"}>
      {!isAccountPage && account?.role === "USER" && (
        <Header account={account} cartCount={cartCount} go={go} onService={() => openService({ type: "HOME" })} onLogout={async () => {
          await api.logout().catch(() => undefined);
          setAccount(null);
          go("/login");
        }} />
      )}
      <main className={isAccountPage ? "login-main" : "page"}>
        {isAccountPage ? (
          <section className="login-layout">
            <div className="login-visual">
              <span className="brand-mark large">商</span>
              <h1>拾光商城</h1>
              <p>选购数码好物，查看订单进度，并通过拾光商城客服处理售后咨询。</p>
            </div>
            {route.name === "register" ? (
              <RegisterPage onRegistered={(username) => {
                setLoginUsername(username);
                notify("ok", "注册成功，请登录商城");
                go("/login");
              }} />
            ) : (
              <LoginPage initialUsername={loginUsername} setAccount={setAccount} go={go} notify={notify} />
            )}
          </section>
        ) : account?.role === "USER" ? (
          <ShopRoutes
            route={route}
            go={go}
            notify={notify}
            handleError={handleError}
            refreshCartCount={refreshCartCount}
            openService={openService}
            account={account}
            onProfileChange={(profile) => setAccount((current) => current ? { ...current, ...profile, mobile: profile.mobile ?? null } : current)}
          />
        ) : <ShellSkeleton />}
      </main>
      {!isAccountPage && account?.role === "USER" && <ShopFooter go={go} />}
      {toast && <div className={`toast ${toast.tone}`}>{toast.text}</div>}
      {account?.role === "USER" && (
        <CustomerServiceDrawer
          key={account.userId}
          open={csOpen}
          context={csContext}
          onClose={() => setCsOpen(false)}
          onError={handleError}
        />
      )}
    </div>
  );
}

function Header({ account, cartCount, go, onService, onLogout }: {
  account: CurrentAccount;
  cartCount: number;
  go: (to: string) => void;
  onService: () => void;
  onLogout: () => void;
}) {
  const [accountOpen, setAccountOpen] = useState(false);
  const [balance, setBalance] = useState<Balance | null>(null);
  const [balanceLoading, setBalanceLoading] = useState(false);
  const [balanceError, setBalanceError] = useState("");

  useEffect(() => {
    if (!accountOpen) return;
    setBalanceLoading(true);
    setBalanceError("");
    api.balance()
      .then(setBalance)
      .catch(() => setBalanceError("余额读取失败"))
      .finally(() => setBalanceLoading(false));
  }, [accountOpen]);

  const openBalance = () => {
    setAccountOpen(false);
    go("/balance");
  };

  return (
    <header className="topbar">
      <button className="brand" onClick={() => go("/")}>
        <span className="brand-mark">商</span>
        <span><strong>拾光商城</strong></span>
      </button>
      <nav>
        <button onClick={() => go("/")}>商品</button>
        <button onClick={() => go("/cart")}>购物车 {cartCount > 0 && <b>{cartCount}</b>}</button>
        <button onClick={() => go("/orders")}>我的订单</button>
        <button onClick={onService}>客服</button>
      </nav>
      <div className="account">
        <button className="account-trigger" onClick={() => setAccountOpen((open) => !open)} aria-expanded={accountOpen}>
          {account.avatarUrl && <img className="account-avatar" src={account.avatarUrl} alt="我的头像" />}
          <span>{account.nickname ?? account.username}</span>
        </button>
        {accountOpen && (
          <div className="account-menu">
            <div className="account-card">
              <strong>{account.nickname ?? account.username}</strong>
              <span>User ID：{account.userId ?? "-"}</span>
              <span>账号：{account.username}</span>
              <span>手机号：{account.mobile ?? "未绑定"}</span>
            </div>
            <button className="balance-menu-item" onClick={openBalance}>
              <span>账户余额</span>
              <strong>{balanceLoading ? "读取中..." : balanceError || money(balance?.availableBalance)}</strong>
            </button>
            <button onClick={() => { setAccountOpen(false); go("/profile"); }}>个人主页</button>
            <button onClick={onLogout}>退出登录</button>
          </div>
        )}
      </div>
    </header>
  );
}

function ShopRoutes(props: {
  route: Route;
  go: (to: string) => void;
  notify: (tone: "ok" | "error", text: string) => void;
  handleError: (error: unknown) => string;
  refreshCartCount: () => Promise<void>;
  openService: (context: CustomerServicePageContext) => void;
  account: CurrentAccount | null;
  onProfileChange: (profile: UserProfile) => void;
}) {
  const { route } = props;
  if (route.name === "profile") return <ProfilePage {...props} />;
  if (route.name === "product") return <ProductDetailPage {...props} productId={route.productId} />;
  if (route.name === "cart") return <CartPage {...props} />;
  if (route.name === "checkout") return <CheckoutPage {...props} />;
  if (route.name === "pay") return <PayPage {...props} orderNo={route.orderNo} />;
  if (route.name === "orders") return <OrdersPage {...props} />;
  if (route.name === "order") return <OrderDetailPage {...props} orderNo={route.orderNo} />;
  if (route.name === "balance") return <BalancePage {...props} />;
  if (route.name === "policies") return <PoliciesPage handleError={props.handleError} />;
  return <HomePage {...props} />;
}

function ProfilePage({ account, onProfileChange, handleError, notify, go }: {
  account: CurrentAccount | null;
  onProfileChange: (profile: UserProfile) => void;
  handleError: (error: unknown) => string;
  notify: (tone: "ok" | "error", text: string) => void;
  go: (to: string) => void;
}) {
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [nickname, setNickname] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true); setError("");
    api.profile().then((value) => {
      if (!active) return;
      setProfile(value); setNickname(value.nickname);
    }).catch((err) => { if (active) setError(handleError(err)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [handleError, attempt]);
  async function save(event: FormEvent) {
    event.preventDefault(); setBusy(true); setError("");
    try {
      const value = await api.updateProfile({ nickname: nickname.trim(), mobile: profile?.mobile ?? "" });
      setProfile(value); setNickname(value.nickname); onProfileChange(value);
      notify("ok", "个人资料已保存");
    } catch (err) { setError(handleError(err)); } finally { setBusy(false); }
  }
  async function upload(file?: File) {
    if (!file) return;
    if (!["image/jpeg", "image/png"].includes(file.type) || file.size > 2 * 1024 * 1024) {
      setError("请选择不超过 2 MB 的 JPG 或 PNG 图片"); return;
    }
    setBusy(true); setError("");
    try {
      const value = await api.uploadAvatar(file);
      setProfile(value); onProfileChange(value); notify("ok", "头像已更新");
    } catch (err) { setError(handleError(err)); } finally { setBusy(false); }
  }
  return <section className="profile-page">
    <h1>个人主页</h1>
    <p className="muted">管理你的头像和个人资料</p>
    {error && <p className="error-text" role="alert">{error}</p>}
    {loading ? <p role="status">正在读取个人资料…</p> : !profile ? <button onClick={() => setAttempt((n) => n + 1)}>重新加载</button> : <div className="profile-layout">
      <aside className="profile-summary">
        {profile.avatarUrl ? <img className="profile-avatar" src={profile.avatarUrl} alt="我的头像" /> : <div className="profile-avatar placeholder-avatar">{profile.nickname.slice(0, 1)}</div>}
        <h2>{profile.nickname}</h2>
        <label className="avatar-upload">更换头像<input type="file" accept="image/png,image/jpeg" disabled={busy} onChange={(event) => { void upload(event.target.files?.[0]); event.target.value = ""; }} /></label>
        <small className="muted">JPG / PNG，最大 2 MB，上传后居中裁剪为方形</small>
        <button onClick={() => go("/orders")}>我的订单</button>
        <button onClick={() => go("/balance")}>账户余额</button>
      </aside>
      <section className="profile-form" aria-labelledby="profile-info-title">
        <h2 id="profile-info-title">个人信息</h2>
        <form className="profile-details" onSubmit={save}>
        <label>登录账号<input value={account?.username ?? ""} readOnly /></label>
        <label>会员等级<input value={memberLevelText(profile.memberLevel)} readOnly /></label>
        <label>昵称<input required maxLength={40} autoComplete="nickname" value={nickname} disabled={busy} onChange={(event) => setNickname(event.target.value)} /></label>
        <button className="primary" disabled={busy}>{busy ? "处理中…" : "保存资料"}</button>
        </form>
        <MembershipUpgrade onUpgraded={(level) => {
          const updated = { ...profile, memberLevel: level };
          setProfile(updated); onProfileChange(updated); notify("ok", "会员升级成功，权益已生效");
        }} />
        <MobileBinding verifiedMobile={profile.verifiedMobile} onSaved={(value) => { setProfile(value); onProfileChange(value); notify("ok", "登录手机号已绑定"); }} />
      </section>
    </div>}
  </section>;
}

function MembershipUpgrade({ onUpgraded }: { onUpgraded: (level: string) => void }) {
  const [status, setStatus] = useState<MembershipStatus | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const submitting = useRef(false);
  useEffect(() => {
    let active = true;
    api.membership().then(value => { if (active) setStatus(value); })
      .catch(err => { if (active) setError(err instanceof Error ? err.message : "会员信息加载失败"); });
    return () => { active = false; };
  }, [attempt]);
  async function upgrade(plan: MembershipStatus["plans"][number]) {
    if (!status || submitting.current) return;
    if (!window.confirm(`从${status.currentLabel}升级为${plan.label}，将扣除账户余额 ${money(plan.upgradePrice)}，长期有效、无需续费。确认升级？`)) return;
    submitting.current = true; setBusy(true); setError("");
    try {
      const value = await api.upgradeMembership(plan.level, status.currentLevel);
      setStatus(value); onUpgraded(value.currentLevel);
    } catch (err) {
      setError(err instanceof Error ? err.message : "升级失败，请重试");
      // 重新查询状态，处理网络中断但服务器已完成升级的情况。
      try { const latest = await api.membership(); setStatus(latest); if (latest.currentLevel !== status.currentLevel) onUpgraded(latest.currentLevel); } catch { /* 保留原始错误 */ }
    } finally { submitting.current = false; setBusy(false); }
  }
  return <section className="membership-upgrade" aria-labelledby="membership-title">
    <h2 id="membership-title">升级会员</h2>
    <p>银卡 29 元，金卡 99 元。按当前等级补差价，银卡升金卡仅需 70 元。长期有效，无需续费。</p>
    {error && <p className="error" role="alert">{error}</p>}
    {!status ? <button type="button" onClick={() => { setError(""); setAttempt(v => v + 1); }}>加载会员信息</button> : <>
      <p>当前：{status.currentLabel}　账户余额：{money(status.balance)}</p>
      {status.currentLevel === "gold" && <p className="muted">您已是最高等级会员，可参加金卡专享活动。</p>}
      <div className="membership-plans">{status.plans.filter(p => p.level !== "normal").map(plan => <article key={plan.level}>
        <h3>{plan.label}</h3><p>{plan.benefit}</p>
        <strong>{plan.upgradeAvailable ? `升级需付 ${money(plan.upgradePrice)}` : plan.level === status.currentLevel ? "当前等级" : "已包含该等级权益"}</strong>
        {plan.upgradeAvailable && <button type="button" className="primary" disabled={busy || status.balance < plan.upgradePrice} onClick={() => upgrade(plan)}>
          {busy ? "处理中…" : status.balance < plan.upgradePrice ? "余额不足" : `升级为${plan.label}`}
        </button>}
      </article>)}</div>
      <small className="muted">使用商城模拟余额支付。升级后新建订单按新等级核验优惠，已有订单金额不变，活动仍需满足有效期及其他条件。</small>
    </>}
  </section>;
}

function LoginPage({ initialUsername, setAccount, go, notify }: {
  initialUsername: string;
  setAccount: (account: CurrentAccount) => void;
  go: (to: string) => void;
  notify: (tone: "ok" | "error", text: string) => void;
}) {
  const [smsMode, setSmsMode] = useState(false);
  const [username, setUsername] = useState(initialUsername);
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  async function submit(event: FormEvent) {
    event.preventDefault();
    setLoading(true);
    setError("");
    try {
      const account = await api.login(username, password);
      if (account.role === "ADMIN") {
        setError("管理员账号请前往管理后台，用户商城仅面向消费者。");
        return;
      }
      setAccount(account);
      notify("ok", "欢迎来到拾光商城");
      go("/");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "登录失败，请稍后再试");
    } finally {
      setLoading(false);
    }
  }

  if (smsMode) return <SmsLoginForm onBack={() => setSmsMode(false)} onLoggedIn={(value) => { setAccount(value); notify("ok", "登录成功"); go("/"); }} />;
  return (
    <form className="login-card" onSubmit={submit}>
      <h2>账号登录</h2>
      <label>账号<input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" /></label>
      <label>密码<input value={password} onChange={(e) => setPassword(e.target.value)} type="password" autoComplete="current-password" /></label>
      {error && <p className="error-text" role="alert">{error}</p>}
      <button className="primary" disabled={loading}>{loading ? "登录中..." : "登录商城"}</button>
      <button type="button" onClick={() => setSmsMode(true)}>使用手机验证码登录</button>
      <p className="auth-switch">还没有账号？ <a href="/register">注册账号</a></p>
    </form>
  );
}

function SmsCodeField({ mobile, purpose, proof, onChange, disabled = false }: {
  mobile: string; purpose: "login" | "bind" | "old"; proof: SmsProof;
  onChange: (value: SmsProof) => void; disabled?: boolean;
}) {
  const [seconds, setSeconds] = useState(0);
  const [sending, setSending] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => {
    if (seconds <= 0) return;
    const timer = window.setTimeout(() => setSeconds((value) => Math.max(0, value - 1)), 1000);
    return () => window.clearTimeout(timer);
  }, [seconds]);
  async function send() {
    setSending(true); setMessage("");
    try {
      const result = await api.sendSms(mobile, purpose);
      onChange({ challengeId: result.challengeId, code: "" });
      setSeconds(result.retryAfter); setMessage("验证码已发送，5 分钟内有效");
    } catch (error) {
      if (error instanceof ApiError && error.status === 429) setSeconds(60);
      setMessage(error instanceof Error ? error.message : "发送失败");
    } finally { setSending(false); }
  }
  return <div className="sms-code-field">
    <label>{purpose === "old" ? "原手机号验证码" : "短信验证码"}
      <input inputMode="numeric" autoComplete="one-time-code" required pattern="[0-9]{6}" maxLength={6}
        value={proof.code} disabled={disabled || sending} onChange={(event) => onChange({ ...proof, code: event.target.value })} placeholder="6 位数字验证码" />
    </label>
    <button type="button" onClick={() => void send()} disabled={disabled || sending || seconds > 0 || !/^1[3-9][0-9]{9}$/.test(mobile)}>
      {sending ? "发送中…" : seconds > 0 ? `${seconds} 秒后重发` : "获取验证码"}
    </button>
    {message && <small role="status">{message}</small>}
  </div>;
}

function SmsLoginForm({ onLoggedIn, onBack }: { onLoggedIn: (account: CurrentAccount) => void; onBack: () => void }) {
  const [mobile, setMobile] = useState("");
  const [proof, setProof] = useState<SmsProof>({ challengeId: "", code: "" });
  const [busy, setBusy] = useState(false);
  const [enabled, setEnabled] = useState(false);
  const [message, setMessage] = useState("正在检查短信服务…");
  useEffect(() => { api.smsStatus().then((result) => { setEnabled(result.enabled); setMessage(result.enabled ? "" : "短信登录暂未开通，请使用账号密码登录"); }).catch(() => setMessage("短信服务暂不可用，请使用账号密码登录")); }, []);
  async function submit(event: FormEvent) {
    event.preventDefault(); setBusy(true); setMessage("");
    try { onLoggedIn(await api.smsLogin(proof)); }
    catch (error) { setMessage(error instanceof Error ? error.message : "登录失败"); }
    finally { setBusy(false); }
  }
  return <form className="login-card" onSubmit={submit}>
    <h2>手机验证码登录</h2>
    <label>手机号<input type="tel" autoComplete="tel" required pattern="1[3-9][0-9]{9}" maxLength={11} value={mobile} disabled={busy}
      onChange={(event) => { setMobile(event.target.value); setProof({ challengeId: "", code: "" }); }} /></label>
    <SmsCodeField mobile={mobile} purpose="login" proof={proof} onChange={setProof} disabled={busy || !enabled} />
    <button type="button" onClick={onBack} disabled={busy}>使用账号密码登录</button>
    {message && <p className="error-text" role="alert">{message}</p>}
    <button className="primary" disabled={busy || !enabled || !proof.challengeId}>{busy ? "登录中…" : "验证并登录"}</button>
  </form>;
}

function MobileBinding({ verifiedMobile, onSaved }: { verifiedMobile?: string | null; onSaved: (profile: UserProfile) => void }) {
  const [editing, setEditing] = useState(false);
  const [mobile, setMobile] = useState("");
  const [proof, setProof] = useState<SmsProof>({ challengeId: "", code: "" });
  const [oldProof, setOldProof] = useState<SmsProof>({ challengeId: "", code: "" });
  const [busy, setBusy] = useState(false);
  const [enabled, setEnabled] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => { api.smsStatus().then((result) => setEnabled(result.enabled)).catch(() => setEnabled(false)); }, []);
  async function submit(event: FormEvent) {
    event.preventDefault(); setBusy(true); setMessage("");
    try {
      onSaved(await api.bindMobile(proof, verifiedMobile ? oldProof : undefined));
      setMobile(""); setProof({ challengeId: "", code: "" }); setOldProof({ challengeId: "", code: "" });
      setMessage("绑定成功，下次可以使用该手机号登录");
      setEditing(false);
    } catch (error) { setMessage(error instanceof Error ? error.message : "绑定失败"); }
    finally { setBusy(false); }
  }
  if (verifiedMobile && !editing) return <section className="mobile-binding">
    <h3>绑定手机号</h3>
    <p>已绑定：{verifiedMobile}</p>
    <button type="button" onClick={() => { setMessage(""); setEditing(true); }}>更换手机号</button>
    {message && <p role="status">{message}</p>}
  </section>;
  return <form className="mobile-binding" onSubmit={submit}>
    <h3>绑定手机号</h3>
    <p>{verifiedMobile ? `已绑定：${verifiedMobile}` : "尚未绑定。验证后可以使用手机号登录当前账号。"}</p>
    {!enabled && <p className="muted">短信服务暂未开通，配置完成后即可绑定。</p>}
    {verifiedMobile && <SmsCodeField key={verifiedMobile} mobile={verifiedMobile} purpose="old" proof={oldProof} onChange={setOldProof} disabled={busy || !enabled} />}
    <label>{verifiedMobile ? "新手机号" : "要绑定的手机号"}<input type="tel" required pattern="1[3-9][0-9]{9}" maxLength={11} value={mobile} disabled={busy || !enabled}
      onChange={(event) => { setMobile(event.target.value); setProof({ challengeId: "", code: "" }); }} /></label>
    <SmsCodeField mobile={mobile} purpose="bind" proof={proof} onChange={setProof} disabled={busy || !enabled} />
    {message && <p role="status">{message}</p>}
    <button className="primary" disabled={busy || !enabled || !proof.challengeId || (!!verifiedMobile && !oldProof.challengeId)}>{busy ? "验证中…" : verifiedMobile ? "验证并更换绑定" : "验证并绑定"}</button>
    {verifiedMobile && <button type="button" disabled={busy} onClick={() => { setEditing(false); setMessage(""); }}>取消更换</button>}
  </form>;
}

function RegisterPage({ onRegistered }: { onRegistered: (username: string) => void }) {
  const [username, setUsername] = useState("");
  const [nickname, setNickname] = useState("");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (password !== confirmation) {
      setError("两次输入的密码不一致");
      return;
    }
    if ([...password].length < 8 || new TextEncoder().encode(password).length > 72) {
      setError("密码至少 8 个字符，且 UTF-8 编码后最多 72 字节");
      return;
    }
    setLoading(true);
    setError("");
    const normalizedUsername = username.toLowerCase();
    try {
      await api.register({ username: normalizedUsername, nickname: nickname.trim(), password });
      onRegistered(normalizedUsername);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "注册失败，请稍后再试");
    } finally {
      setLoading(false);
    }
  }

  return (
    <form className="login-card" onSubmit={submit}>
      <h2>注册账号</h2>
      <label>账号
        <input name="username" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username"
          required minLength={3} maxLength={32} pattern="[A-Za-z0-9_]{3,32}" aria-describedby="register-username-hint" />
        <small className="muted" id="register-username-hint">3–32 位英文字母、数字或下划线</small>
      </label>
      <label>昵称
        <input name="nickname" value={nickname} onChange={(e) => setNickname(e.target.value)} autoComplete="nickname" required maxLength={40} />
      </label>
      <label>密码
        <input name="password" type="password" value={password} onChange={(e) => setPassword(e.target.value)}
          autoComplete="new-password" required minLength={8} maxLength={72} aria-describedby="register-password-hint" />
        <small className="muted" id="register-password-hint">至少 8 个字符，最多 72 个 UTF-8 字节</small>
      </label>
      <label>确认密码
        <input name="passwordConfirmation" type="password" value={confirmation} onChange={(e) => setConfirmation(e.target.value)}
          autoComplete="new-password" required maxLength={72} />
      </label>
      {error && <p className="error-text" role="alert">{error}</p>}
      <button className="primary" disabled={loading}>{loading ? "注册中..." : "创建账号"}</button>
      <p className="auth-switch">已有账号？ <a href="/login">返回登录</a></p>
    </form>
  );
}

function HomePage({ go, notify, handleError, refreshCartCount, openService }: PageProps) {
  const [products, setProducts] = useState<ShopProduct[]>([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [categories, setCategories] = useState<string[]>([]);
  const [keyword, setKeyword] = useState("");
  const [category, setCategory] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => { api.categories().then(setCategories).catch((err) => setError(handleError(err))); }, [handleError]);
  const promotedProducts = useMemo(() => products.filter((product) => product.promotion), [products]);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError("");
    api.productPage({ keyword, category, page, size: 12 })
      .then((result) => { if (active) { setProducts(result.items); setTotalPages(result.totalPages); } })
      .catch((err) => { if (active) setError(handleError(err)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [category, handleError, keyword, page]);

  async function add(product: ShopProduct) {
    try {
      await api.addCartItem(product.productId, 1);
      await refreshCartCount();
      notify("ok", "已加入购物车");
    } catch (err) {
      notify("error", handleError(err));
    }
  }

  return (
    <>
      <section className="shop-hero">
        <div>
          <h1>拾光商城精选数码好物</h1>
          <p>真实商城购买链路：浏览、加入购物车、余额支付、订单查询与客服售后。</p>
        </div>
        <button onClick={() => openService({ type: "HOME" })}>咨询客服</button>
      </section>
      <CampaignSection products={promotedProducts} selectedCategory={category} setCategory={(value) => { setCategory(value); setPage(0); }} />
      <section className="filters">
        <input placeholder="搜索商品名称或描述" value={keyword} onChange={(e) => { setKeyword(e.target.value); setPage(0); }} />
        <select value={category} onChange={(e) => { setCategory(e.target.value); setPage(0); }}>
          <option value="">全部分类</option>
          {categories.map((item) => <option key={item} value={item}>{item}</option>)}
        </select>

      </section>
      <DataState loading={loading} error={error} empty={!products.length} emptyText="暂时没有匹配商品。">
        <div className="product-grid">
          {products.map((product) => (
            <article className="product-card" key={product.productId}>
              <ProductArt product={product} />
              <div className="card-body">
                <span className="pill">{product.category}</span>
                <h3>{product.name}</h3>
                <p>{product.description}</p>
                {product.promotion && <PromotionBadge product={product} />}
                <strong>{money(product.price)}</strong>
                <div className="meta-line">
                  <span>{product.supportsSevenDayReturn ? "支持 7 天无理由" : "特殊售后规则"}</span>
                  <span>{product.stockQuantity > 0 ? `库存 ${product.stockQuantity}` : "已售罄"}</span>
                </div>
                <div className="actions">
                  <button onClick={() => go(`/products/${product.productId}`)}>查看详情</button>
                  <button className="primary" disabled={!product.purchaseAvailable} onClick={() => add(product)}>
                    {product.purchaseAvailable ? "加入购物车" : "暂不可买"}
                  </button>
                </div>
              </div>
            </article>
          ))}
        </div>
      </DataState>
      <Pagination page={page} totalPages={totalPages} loading={loading} onChange={setPage} />
    </>
  );
}

function CampaignSection({ products, selectedCategory, setCategory }: {
  products: ShopProduct[];
  selectedCategory: string;
  setCategory: (category: string) => void;
}) {
  const campaignVenues = useMemo(() => {
    const group = new Map<string, ShopProduct[]>();
    products.forEach((product) => {
      if (!product.promotion) return;
      const list = group.get(product.promotion.promotionName) ?? [];
      list.push(product);
      group.set(product.promotion.promotionName, list);
    });
    return Array.from(group.entries()).map(([promotionName, items]) => ({
      key: promotionName,
      promotionName,
      count: items.length,
      lowestPrice: Math.min(...items.map((item) => item.promotion?.promotionPrice ?? item.price)),
      title: promotionName,
      description: items[0]?.promotion?.discountSummary ?? "活动价和适用条件会在商品卡片、详情页和结算页同步展示。",
      primaryCategory: items[0]?.category ?? "",
      categories: Array.from(new Set(items.map((item) => item.category)))
    })).sort((left, right) => right.count - left.count || left.promotionName.localeCompare(right.promotionName, "zh-Hans-CN"));
  }, [products]);
  const campaignSlides = useMemo(() => {
    const featuredVenues = campaignVenues.slice(0, 5);
    return [
      {
        key: "all",
        label: "示例 618 年中活动",
        title: "多会场活动正在进行",
        description: "消费电子、数码国补、智能家居、生活小家电和运动户外商品已接入活动价，商品详情页会同步展示当前活动规则。",
        count: products.length,
        category: ""
      },
      ...featuredVenues.map((item) => ({
        key: item.key,
        label: item.title,
        title: `${item.title}正在进行`,
        description: item.description,
        count: item.count,
        category: item.primaryCategory
      }))
    ];
  }, [campaignVenues, products.length]);
  const [activeSlide, setActiveSlide] = useState(0);
  const currentSlide = campaignSlides[activeSlide] ?? campaignSlides[0];

  useEffect(() => {
    if (campaignSlides.length <= 1) return;
    const timer = window.setInterval(() => {
      setActiveSlide((index) => (index + 1) % campaignSlides.length);
    }, 4200);
    return () => window.clearInterval(timer);
  }, [campaignSlides.length]);

  useEffect(() => {
    setActiveSlide(0);
  }, [campaignSlides.length]);

  const switchSlide = (nextIndex: number) => {
    const length = campaignSlides.length || 1;
    setActiveSlide((nextIndex + length) % length);
  };

  return (
    <section className="campaign-panel">
      <div className="campaign-main" aria-live="polite">
        <div className="campaign-copy" key={currentSlide.key}>
          <span>{currentSlide.label}</span>
          <h2>{currentSlide.title}</h2>
          <p>{currentSlide.description}</p>
          <div className="campaign-stats">
            <b>{currentSlide.count}</b><small>款参与活动</small>
          </div>
          <small className="campaign-note">具体可享价格以会员等级、活动条件和结算页为准。</small>
        </div>
        <div className="campaign-controls">
          <button aria-label="上一个活动" onClick={() => switchSlide(activeSlide - 1)}>‹</button>
          <div className="campaign-dots" aria-label="活动轮播">
            {campaignSlides.map((slide, index) => (
              <button
                key={slide.key}
                className={index === activeSlide ? "active" : ""}
                aria-label={`切换到${slide.label}`}
                onClick={() => switchSlide(index)}
              />
            ))}
          </div>
          <button aria-label="下一个活动" onClick={() => switchSlide(activeSlide + 1)}>›</button>
        </div>
      </div>
      <div className="campaign-venues">
        <button className={!selectedCategory ? "active" : ""} onClick={() => setCategory("")}>
          <strong>全部会场</strong>
          <span>查看所有 618 商品</span>
        </button>
        {campaignVenues.map((item) => (
          <button
            key={item.key}
            className={selectedCategory && item.categories.includes(selectedCategory) ? "active" : ""}
            onClick={() => setCategory(item.primaryCategory)}
          >
            <strong>{item.title}</strong>
            <span>{item.count} 款，{money(item.lowestPrice)} 起</span>
          </button>
        ))}
      </div>
    </section>
  );
}

function ProductDetailPage({ productId, go, notify, handleError, refreshCartCount, openService }: PageProps & { productId: number }) {
  const [product, setProduct] = useState<ShopProduct | null>(null);
  const [quantity, setQuantity] = useState(1);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    setLoading(true);
    api.product(productId)
      .then(setProduct)
      .catch((err) => setError(handleError(err)))
      .finally(() => setLoading(false));
  }, [handleError, productId]);

  async function addCart() {
    if (!product) return;
    setSubmitting(true);
    try {
      await api.addCartItem(product.productId, quantity);
      await refreshCartCount();
      notify("ok", "已加入购物车");
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setSubmitting(false);
    }
  }

  async function buyNow() {
    if (!product) return;
    setSubmitting(true);
    try {
      const order = await api.createOrder({ source: "DIRECT_BUY", productId, quantity });
      go(`/pay/${encodeURIComponent(order.orderNo)}`);
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <DataState loading={loading} error={error} empty={!product} emptyText="商品不存在或已下架。">
      {product && (
        <section className="detail-layout">
          <ProductArt product={product} size="large" />
          <div className="detail-info">
            <span className="pill">{product.category}</span>
            <h1>{product.name}</h1>
            <p>{product.description}</p>
            {product.promotion && <PromotionPanel product={product} />}
            <strong className="price">{money(product.price)}</strong>
            <div className="info-grid">
              <span>库存</span><b>{product.stockQuantity}</b>
              <span>售后</span><b>{product.afterSaleNote ?? "按拾光商城售后规则处理"}</b>
            </div>
            <label className="qty">数量<input type="number" min={1} max={Math.max(product.stockQuantity, 1)} value={quantity} onChange={(e) => setQuantity(Number(e.target.value))} /></label>
            <div className="actions">
              <button onClick={() => openService({ type: "PRODUCT_DETAIL", productId })}>咨询这件商品</button>
              <button disabled={!product.purchaseAvailable || submitting} onClick={addCart}>加入购物车</button>
              <button className="primary" disabled={!product.purchaseAvailable || submitting} onClick={buyNow}>立即购买</button>
            </div>
          </div>
        </section>
      )}
    </DataState>
  );
}

function PromotionBadge({ product }: { product: ShopProduct }) {
  if (!product.promotion) return null;
  return (
    <div className="promotion-badge">
      <span>{product.promotion.promotionName}</span>
      <b>{money(product.promotion.promotionPrice)}</b>
    </div>
  );
}

function PromotionPanel({ product }: { product: ShopProduct }) {
  if (!product.promotion) return null;
  return (
    <section className="promotion-panel">
      <div>
        <span>618 活动</span>
        <h2>{product.promotion.promotionName}</h2>
      </div>
      <strong>{money(product.promotion.promotionPrice)}</strong>
      <p>{product.promotion.discountSummary}</p>
      <small>{time(product.promotion.startAt)} 至 {time(product.promotion.endAt)}</small>
    </section>
  );
}

function CartPage({ go, notify, handleError, refreshCartCount, openService }: PageProps) {
  const [cart, setCart] = useState<Cart | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [busyId, setBusyId] = useState<number | null>(null);
  const [quantityDrafts, setQuantityDrafts] = useState<Record<number, string>>({});

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setCart(await api.cart());
    } catch (err) {
      setError(handleError(err));
    } finally {
      setLoading(false);
    }
  }, [handleError]);
  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (!cart) return;
    setQuantityDrafts(Object.fromEntries(cart.items.map((item) => [item.itemId, `${item.quantity}`])));
  }, [cart]);

  async function update(item: CartItem, body: { quantity?: number; selected?: boolean }) {
    setBusyId(item.itemId);
    try {
      setCart(await api.updateCartItem(item.itemId, body));
      await refreshCartCount();
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setBusyId(null);
    }
  }

  async function remove(item: CartItem) {
    setBusyId(item.itemId);
    try {
      await api.deleteCartItem(item.itemId);
      await load();
      await refreshCartCount();
      notify("ok", "已从购物车移除");
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setBusyId(null);
    }
  }

  function changeQuantityDraft(item: CartItem, value: string) {
    if (/^\d*$/.test(value)) {
      setQuantityDrafts((drafts) => ({ ...drafts, [item.itemId]: value }));
    }
  }

  async function commitQuantity(item: CartItem) {
    const next = Number(quantityDrafts[item.itemId]);
    if (!Number.isInteger(next) || next < 1) {
      setQuantityDrafts((drafts) => ({ ...drafts, [item.itemId]: `${item.quantity}` }));
      notify("error", "商品数量至少为 1");
      return;
    }
    if (next === item.quantity) return;
    await update(item, { quantity: next });
  }

  async function stepQuantity(item: CartItem, delta: number) {
    const next = Math.max(1, item.quantity + delta);
    if (next === item.quantity) return;
    setQuantityDrafts((drafts) => ({ ...drafts, [item.itemId]: `${next}` }));
    await update(item, { quantity: next });
  }

  const canCheckout = !!cart?.items.some((item) => item.selected && item.settlementAvailable);
  return (
    <DataState loading={loading} error={error} empty={!cart?.items.length} emptyText="购物车还是空的，去挑选拾光商城的商品吧。">
      {cart && (
        <section className="two-col">
          <div className="list-panel">
            <h1>购物车</h1>
            {cart.items.map((item) => (
              <div className="cart-row" key={item.itemId}>
                <input type="checkbox" checked={item.selected} disabled={busyId === item.itemId || !item.settlementAvailable} onChange={(e) => update(item, { selected: e.target.checked })} />
                <button className="cart-product-link" onClick={() => go(`/products/${item.productId}`)} aria-label={`查看${item.productName}详情`}>
                  <ProductThumb name={item.productName} imageUrl={item.productImageUrl} />
                  <span>
                    <h3>{item.productName}</h3>
                    <p>{item.unavailableReason ?? `库存 ${item.stockQuantity}`}</p>
                    <CartPrice item={item} />
                  </span>
                </button>
                <div className="quantity-control">
                  <button disabled={busyId === item.itemId || item.quantity <= 1} onClick={() => stepQuantity(item, -1)} aria-label={`减少${item.productName}数量`}>−</button>
                  <input
                    className="small-input"
                    inputMode="numeric"
                    value={quantityDrafts[item.itemId] ?? `${item.quantity}`}
                    disabled={busyId === item.itemId}
                    onChange={(e) => changeQuantityDraft(item, e.target.value)}
                    onBlur={() => commitQuantity(item)}
                    onKeyDown={(e) => {
                      if (e.key === "Enter") {
                        e.currentTarget.blur();
                      }
                    }}
                  />
                  <button disabled={busyId === item.itemId || item.quantity >= item.stockQuantity} onClick={() => stepQuantity(item, 1)} aria-label={`增加${item.productName}数量`}>+</button>
                </div>
                <b>{money(item.unitPrice * item.quantity)}</b>
                <button disabled={busyId === item.itemId} onClick={() => remove(item)}>删除</button>
              </div>
            ))}
          </div>
          <aside className="summary">
            <h2>结算</h2>
            <p>已选 {cart.selectedItemCount} 件</p>
            <strong>{money(cart.selectedTotalAmount)}</strong>
            <button className="primary" disabled={!canCheckout} onClick={() => go("/checkout")}>去确认订单</button>
            <button onClick={() => openService({ type: "CART" })}>购物车咨询</button>
          </aside>
        </section>
      )}
    </DataState>
  );
}

function CartPrice({ item }: { item: CartItem }) {
  const hasPromotion = !!item.promotionName && item.promotionPrice != null;
  const discounted = hasPromotion && item.promotionApplied && item.unitPrice < item.originalUnitPrice;
  return (
    <div className="cart-price">
      {discounted ? (
        <div className="price-pair">
          <span>{money(item.originalUnitPrice)}</span>
          <strong>{money(item.unitPrice)}</strong>
        </div>
      ) : (
        <strong>{money(item.unitPrice)}</strong>
      )}
      {hasPromotion && (
        <small className={item.promotionApplied ? "promo-ok" : "promo-locked"}>
          {item.promotionName}：{item.promotionCondition}
        </small>
      )}
    </div>
  );
}

function CheckoutPage({ go, account, notify, handleError, refreshCartCount }: PageProps) {
  const [cart, setCart] = useState<Cart | null>(null);
  const [remark, setRemark] = useState("");
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    api.cart().then(setCart).catch((err) => setError(handleError(err))).finally(() => setLoading(false));
  }, [handleError]);

  const selected = cart?.items.filter((item) => item.selected && item.settlementAvailable) ?? [];
  async function submit() {
    setSubmitting(true);
    try {
      const order = await api.createOrder({ source: "CART", cartItemIds: selected.map((item) => item.itemId), remark });
      await refreshCartCount();
      go(`/pay/${encodeURIComponent(order.orderNo)}`);
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <DataState loading={loading} error={error} empty={!selected.length} emptyText="没有可结算商品，请先在购物车勾选可售商品。">
      <section className="two-col">
        <div className="list-panel">
          <h1>确认订单</h1>
          {selected.map((item) => <OrderLine key={item.itemId} name={item.productName} quantity={item.quantity} amount={item.unitPrice * item.quantity} />)}
          <label>订单备注<textarea value={remark} onChange={(e) => setRemark(e.target.value)} placeholder="给拾光商城仓配团队的备注" /></label>
        </div>
        <aside className="summary">
          <h2>收货账号</h2>
          <p>{account?.nickname} / {account?.mobile}</p>
          <strong>{money(cart?.selectedTotalAmount)}</strong>
          <button className="primary" disabled={submitting} onClick={submit}>{submitting ? "提交中..." : "提交订单"}</button>
        </aside>
      </section>
    </DataState>
  );
}

function PayPage({ orderNo, go, notify, handleError }: PageProps & { orderNo: string }) {
  const [order, setOrder] = useState<ShopOrder | null>(null);
  const [balance, setBalance] = useState<Balance | null>(null);
  const [loading, setLoading] = useState(true);
  const [paying, setPaying] = useState(false);
  const [error, setError] = useState("");
  const enough = (balance?.availableBalance ?? 0) >= (order?.totalAmount ?? Infinity);
  useEffect(() => {
    Promise.all([api.order(orderNo), api.balance()])
      .then(([nextOrder, nextBalance]) => { setOrder(nextOrder); setBalance(nextBalance); })
      .catch((err) => setError(handleError(err)))
      .finally(() => setLoading(false));
  }, [handleError, orderNo]);

  async function pay() {
    setPaying(true);
    try {
      await api.pay(orderNo);
      notify("ok", "支付成功");
      go(`/orders/${encodeURIComponent(orderNo)}`);
    } catch (err) {
      notify("error", handleError(err));
    } finally {
      setPaying(false);
    }
  }

  return (
    <DataState loading={loading} error={error} empty={!order || !balance} emptyText="订单或余额信息不可用。">
      {order && balance && (
        <section className="payment-panel">
          <h1>模拟余额支付</h1>
          <p>这是拾光商城的模拟余额支付，不是真实支付平台扣款。</p>
          <div className="pay-box">
            <span>订单号</span><b>{order.orderNo}</b>
            <span>订单金额</span><b>{money(order.totalAmount)}</b>
            <span>当前余额</span><b>{money(balance.availableBalance)}</b>
            <span>支付状态</span><b>{statusText[order.paymentStatus] ?? order.paymentStatus}</b>
          </div>
          {!enough && <p className="error-text">余额不足，无法完成支付。</p>}
          <button className="primary" disabled={!enough || paying || order.paymentStatus === "PAID"} onClick={pay}>{paying ? "支付中..." : "确认支付"}</button>
        </section>
      )}
    </DataState>
  );
}

function OrdersPage({ go, handleError, openService }: PageProps) {
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [orders, setOrders] = useState<ShopOrder[]>([]);
  const [status, setStatus] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    setLoading(true);
    setError("");
    api.orderPage(status, page, 10)
      .then((result) => { if (active) { setOrders(result.items); setTotalPages(result.totalPages); } })
      .catch((err) => { if (active) setError(handleError(err)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [handleError, status, page]);
  return (
    <>
      <section className="section-head">
        <h1>我的订单</h1>
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
          <option value="">全部状态</option>
          <option value="PENDING_PAYMENT">待支付</option>
          <option value="PENDING_SHIPMENT">待发货</option>
          <option value="SHIPPED">已发货</option>
          <option value="DELIVERED">已签收</option>
        </select>
      </section>
      <DataState loading={loading} error={error} empty={!orders.length} emptyText="还没有订单。">
        <div className="order-list">
          {orders.map((order) => (
            <article className="order-card" key={order.orderNo}>
              <div><h3>{order.itemSummary}</h3><p>{order.orderNo} · {time(order.createdAt)}</p></div>
              <strong>{money(order.totalAmount)}</strong>
              <span className="pill">{statusText[order.orderStatus] ?? order.orderStatus}</span>
              <div className="actions">
                {order.orderStatus === "PENDING_PAYMENT" && <button onClick={() => go(`/pay/${order.orderNo}`)}>去支付</button>}
                <button onClick={() => openService({ type: "ORDER_DETAIL", orderNo: order.orderNo })}>咨询</button>
                <button className="primary" onClick={() => go(`/orders/${order.orderNo}`)}>详情</button>
              </div>
            </article>
          ))}
        </div>
      </DataState>
      <Pagination page={page} totalPages={totalPages} loading={loading} onChange={setPage} />
    </>
  );
}

function OrderDetailPage({ orderNo, go, handleError, openService }: PageProps & { orderNo: string }) {
  const [order, setOrder] = useState<ShopOrder | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    api.order(orderNo).then(setOrder).catch((err) => setError(handleError(err))).finally(() => setLoading(false));
  }, [handleError, orderNo]);
  return (
    <DataState loading={loading} error={error} empty={!order} emptyText="订单不存在或无权访问。">
      {order && (
        <section className="detail-stack">
          <div className="section-head">
            <div><h1>订单详情</h1><p>{order.orderNo}</p></div>
            <div className="actions">
              {order.orderStatus === "PENDING_PAYMENT" && <button onClick={() => go(`/pay/${order.orderNo}`)}>继续支付</button>}
              <button className="primary" onClick={() => openService({ type: "ORDER_DETAIL", orderNo: order.orderNo })}>联系拾光客服</button>
            </div>
          </div>
          <div className="info-grid wide">
            <span>订单状态</span><b>{statusText[order.orderStatus] ?? order.orderStatus}</b>
            <span>支付状态</span><b>{statusText[order.paymentStatus] ?? order.paymentStatus}</b>
            <span>履约状态</span><b>{order.fulfillmentStatus ?? "-"}</b>
            <span>物流单号</span><b>{order.logisticsNo ?? "暂无物流单号"}</b>
            <span>下单时间</span><b>{time(order.createdAt)}</b>
            <span>支付时间</span><b>{time(order.paidAt)}</b>
          </div>
          <div className="list-panel">
            <h2>商品明细</h2>
            {order.items.map((item) => <OrderLine key={`${item.productId}-${item.productName}`} name={item.productName} quantity={item.quantity} amount={item.unitPrice * item.quantity} />)}
          </div>
          <aside className="summary inline">
            <span>订单总额</span><strong>{money(order.totalAmount)}</strong>
            <p>{order.afterSaleAvailable ? `可咨询售后：${order.availableAfterSaleTypes.join(" / ")}` : "当前订单暂无可发起售后类型"}</p>
          </aside>
        </section>
      )}
    </DataState>
  );
}

function BalancePage({ handleError }: PageProps) {
  const [balance, setBalance] = useState<Balance | null>(null);
  const [items, setItems] = useState<BalanceTransaction[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    Promise.all([api.balance(), api.balanceTransactions()])
      .then(([nextBalance, nextItems]) => { setBalance(nextBalance); setItems(nextItems); })
      .catch((err) => setError(handleError(err)))
      .finally(() => setLoading(false));
  }, [handleError]);
  return (
    <DataState loading={loading} error={error} empty={!balance} emptyText="余额账户不可用。">
      {balance && (
        <section className="detail-stack">
          <div className="balance-hero">
            <div><span>模拟账户余额</span><strong>{money(balance.availableBalance)}</strong><p>演示账户余额不代表真实资金账户。</p></div>
          </div>
          <div className="list-panel">
            <h2>余额流水</h2>
            {!items.length ? <StateBlock title="暂无流水" text="产生支付或售后退款后会展示在这里。" /> : items.map((item) => (
              <div className="transaction-row" key={item.transactionNo}>
                <div><b>{item.type === "MEMBERSHIP_UPGRADE" ? "会员升级" : item.type}</b><p>{item.remark ?? item.transactionNo}</p></div>
                <strong className={item.amount >= 0 ? "income" : "expense"}>{money(item.amount)}</strong>
                <span>{money(item.balanceBefore)} &gt; {money(item.balanceAfter)}</span>
                <time>{time(item.createdAt)}</time>
              </div>
            ))}
          </div>
        </section>
      )}
    </DataState>
  );
}

function PoliciesPage({ handleError }: { handleError: (error: unknown) => string }) {
  const [policies, setPolicies] = useState<AfterSalePolicy[]>([]);
  const [faqs, setFaqs] = useState<FaqEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    Promise.all([api.afterSalePolicies(), api.faqs()])
      .then(([nextPolicies, nextFaqs]) => { setPolicies(nextPolicies); setFaqs(nextFaqs); })
      .catch((err) => setError(handleError(err)))
      .finally(() => setLoading(false));
  }, [handleError]);

  return (
    <DataState loading={loading} error={error} empty={!policies.length && !faqs.length} emptyText="暂时没有政策内容。">
      <section className="policy-page">
        <div className="section-head">
          <div>
            <h1>拾光商城服务政策</h1>
            <p>退款、退货、换货、发票、配送和活动优惠说明。</p>
          </div>
        </div>
        <div className="policy-grid">
          {policies.map((policy) => (
            <article className="policy-card" key={policy.sceneKey}>
              <h2>{policy.title}</h2>
              <p>{policy.content}</p>
              <dl>
                <dt>适用条件</dt><dd>{policy.applicableConditions || policy.eligibility}</dd>
                <dt>不适用</dt><dd>{policy.exclusionConditions || "-"}</dd>
                <dt>所需凭证</dt><dd>{policy.requiredEvidence || "-"}</dd>
              </dl>
            </article>
          ))}
        </div>
        <div className="list-panel">
          <h2>常见问题</h2>
          {faqs.map((faq) => (
            <div className="faq-row" key={`${faq.category}-${faq.question}`}>
              <span>{faq.category}</span>
              <b>{faq.question}</b>
              <p>{faq.answer}</p>
            </div>
          ))}
        </div>
      </section>
    </DataState>
  );
}

function CustomerServiceDrawer({ open, context, onClose, onError }: {
  open: boolean;
  context: CustomerServicePageContext;
  onClose: () => void;
  onError: (error: unknown) => string;
}) {
  const [messages, setMessages] = useState<CsMessage[]>([
    { from: "agent", text: "您好，我是拾光商城的客服助手，请问有什么可以帮您？" }
  ]);
  const [input, setInput] = useState("");
  const [sessionId, setSessionId] = useState<string | undefined>();
  const [loading, setLoading] = useState(false);
  const busyRef = useRef(false);
  const restored = useRef(false);
  const [sessions, setSessions] = useState<ServiceConversation[]>([]);
  const [memories, setMemories] = useState<ServiceMemory[]>([]);
  const [memoryChoice, setMemoryChoice] = useState("delivery:顺丰速运");
  const [restoreLoading, setRestoreLoading] = useState(false);
  const [panelError, setPanelError] = useState("");
  useEffect(() => {
    if (!open) return;
    let active = true;
    setRestoreLoading(true);
    Promise.all([api.serviceSessions(), api.serviceMemories()]).then(([history, saved]) => {
      if (!active) return;
      setSessions(history); setMemories(saved);
      if (!restored.current && history.length) {
        setSessionId(history[0].messages.at(-1)?.response?.sessionId ?? history[0].sessionId);
        setMessages(history[0].messages);
      }
      restored.current = true;
    }).catch((err) => { if (active) setPanelError(onError(err)); })
      .finally(() => { if (active) setRestoreLoading(false); });
    return () => { active = false; };
  }, [open, onError]);
  if (!open) return null;

  function contextTagForMessage(pageContext: CustomerServicePageContext) {
    if (pageContext.type === "PRODUCT_DETAIL") return "已附带商品信息";
    if (pageContext.type === "ORDER_DETAIL") return pageContext.orderNo ? `已附带订单信息：${pageContext.orderNo}` : "已附带订单信息";
    if (pageContext.type === "CART") return "已附带购物车信息";
    return undefined;
  }

  async function send() {
    const text = input.trim();
    if (busyRef.current || restoreLoading || !text) return;
    busyRef.current = true;
    setInput("");
    setLoading(true);
    setMessages((prev) => [...prev, { from: "user", text, contextTag: contextTagForMessage(context) }]);
    try {
      const response = await api.chat({ message: text, sessionId, pageContext: context });
      setSessionId(response.sessionId);
      void api.serviceMemories().then(setMemories).catch(() => undefined);
      void api.serviceSessions().then(setSessions).catch(() => undefined);
      setMessages((prev) => [...prev, { from: "agent", text: response.answer, response }]);
    } catch (err) {
      setMessages((prev) => [...prev, { from: "system", text: onError(err) || "客服繁忙，请稍后再试。" }]);
    } finally {
      busyRef.current = false;
      setLoading(false);
    }
  }

  async function decide(response: CustomerServiceResponse, decision: "APPROVED" | "REJECTED") {
    if (busyRef.current) return;
    if (!response.resumeToken) return;
    busyRef.current = true;
    setLoading(true);
    try {
      const next = await api.resume({
        sessionId: response.sessionId,
        resumeToken: response.resumeToken,
        decision: decision === "APPROVED" ? "CONFIRM_SUBMIT" : "CANCEL_SUBMIT",
        relatedOrderNo: response.relatedOrderNo,
        relatedAfterSaleNo: response.relatedAfterSaleNo
      });
      setSessionId(next.sessionId);
      void api.serviceSessions().then(setSessions).catch(() => undefined);
      setMessages((prev) => [...prev, { from: "agent", text: next.answer, response: next }]);
    } catch (err) {
      setMessages((prev) => [...prev, { from: "system", text: onError(err) || "客服繁忙，请稍后再试。" }]);
    } finally {
      busyRef.current = false;
      setLoading(false);
    }
  }

  return (
    <aside className="service-drawer">
      <div className="drawer-head">
        <div><b>拾光客服</b><span>{context.type}</span></div>
        <button onClick={onClose}>关闭</button>
      </div>
      <div className="actions">
        <button disabled={loading || restoreLoading} onClick={() => { setSessionId(undefined); setMessages([]); }}>新咨询</button>
        <select aria-label="历史咨询" value="" disabled={loading || restoreLoading} onChange={(e) => {
          const previous = sessions.find((item) => item.sessionId === e.target.value);
          if (previous) { setSessionId(previous.messages.at(-1)?.response?.sessionId ?? previous.sessionId); setMessages(previous.messages); }
        }}><option value="">查看历史咨询</option>{sessions.map((item) => <option key={item.sessionId} value={item.sessionId}>{item.updatedAt.replace("T", " ")}</option>)}</select>
      </div>
      <details><summary>客服记忆</summary>
        <p>配送与品类偏好保留 180 天，近期咨询主题保留 30 天，可随时删除。</p>
        {memories.map((memory) => <div key={memory.id}>{memory.value} <button disabled={loading || restoreLoading} onClick={async () => {
          try { await api.forget(memory.id); setMemories(await api.serviceMemories()); }
          catch (err) { setPanelError(onError(err)); }
        }}>删除</button></div>)}
        <select aria-label="选择记忆偏好" value={memoryChoice} onChange={(e) => setMemoryChoice(e.target.value)}>
          {["delivery:顺丰速运", "delivery:普通快递", "category:手机", "category:耳机", "category:充电器", "category:音箱", "category:平板", "category:笔记本"].map((value) => <option key={value} value={value}>{value.split(":")[1]}</option>)}
        </select>
        <button disabled={loading || restoreLoading} onClick={async () => {
          try { const [key, value] = memoryChoice.split(":"); setMemories(await api.remember(key, value)); }
          catch (err) { setPanelError(onError(err)); }
        }}>记住偏好</button>
      </details>
      {restoreLoading && <p>正在恢复历史咨询…</p>}
      {panelError && <p role="alert">{panelError}</p>}
      <div className="messages">
        {messages.map((message, index) => (
          <div className={`message ${message.from}`} key={index}>
            <p>{message.text}</p>
            {message.contextTag && <span className="message-context-tag">{message.contextTag}</span>}
            {message.response?.confirmRequired && (
              <div className="confirm-card">
                <b>{message.response.confirmationTitle ?? "需要确认"}</b>
                <span>{message.response.confirmationSummary}</span>
                <button className="primary" disabled={loading || restoreLoading} onClick={() => decide(message.response!, "APPROVED")}>确认提交申请</button>
                <button disabled={loading || restoreLoading} onClick={() => decide(message.response!, "REJECTED")}>暂不提交</button>
              </div>
            )}
          </div>
        ))}
        {loading && <div className="message system"><p>拾光客服正在处理，请稍候...</p></div>}
      </div>
      <div className="drawer-input">
        <input
          value={input}
          disabled={loading || restoreLoading}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") {
              e.preventDefault();
              void send();
            }
          }}
          placeholder={loading ? "拾光客服正在回复，请稍候" : "请输入您的问题"}
        />
        <button className="primary" disabled={loading || restoreLoading} onClick={send}>{loading ? "等待中" : "发送"}</button>
      </div>
    </aside>
  );
}

type PageProps = {
  go: (to: string) => void;
  notify: (tone: "ok" | "error", text: string) => void;
  handleError: (error: unknown) => string;
  refreshCartCount: () => Promise<void>;
  openService: (context: CustomerServicePageContext) => void;
  account: CurrentAccount | null;
};

function DataState({ loading, error, empty, emptyText, children }: {
  loading: boolean;
  error: string;
  empty: boolean;
  emptyText: string;
  children: React.ReactNode;
}) {
  if (loading) return <StateBlock title="加载中" text="正在连接拾光商城..." />;
  if (error) return <StateBlock title="请求失败" text={error} />;
  if (empty) return <StateBlock title="暂无数据" text={emptyText} />;
  return <>{children}</>;
}

function StateBlock({ title, text }: { title: string; text: string }) {
  return <section className="state-block"><h2>{title}</h2><p>{text}</p></section>;
}

function ShellSkeleton() {
  return <div className="page"><StateBlock title="加载中" text="正在进入拾光商城..." /></div>;
}

function ShopFooter({ go }: { go: (to: string) => void }) {
  return (
    <footer className="shop-footer">
      <button onClick={() => go("/policies")}>政策解读和FAQ</button>
    </footer>
  );
}

function ProductArt({ product, size }: { product: ShopProduct; size?: "large" }) {
  const className = `product-art ${size ?? ""}`;
  if (product.imageUrl) {
    return (
      <div className={className}>
        <img src={product.imageUrl} alt={product.name} />
      </div>
    );
  }
  return <div className={className}><span>{product.name.slice(0, 2)}</span><small>{product.category}</small></div>;
}

function ProductThumb({ name, imageUrl }: { name: string; imageUrl?: string | null }) {
  if (imageUrl) {
    return <div className="thumb"><img src={imageUrl} alt="" /></div>;
  }
  return <div className="thumb">{name.slice(0, 1)}</div>;
}

function OrderLine({ name, quantity, amount }: { name: string; quantity: number; amount: number }) {
  return <div className="order-line"><span>{name} x{quantity}</span><b>{money(amount)}</b></div>;
}

createRoot(document.getElementById("root")!).render(<App />);

function Pagination({ page, totalPages, loading, onChange }: {
  page: number; totalPages: number; loading: boolean; onChange: (page: number) => void;
}) {
  return <nav className="actions" aria-label="分页">
    <button disabled={loading || page === 0} onClick={() => onChange(page - 1)}>上一页</button>
    <span aria-live="polite">第 {page + 1} / {Math.max(1, totalPages)} 页</span>
    <button disabled={loading || page + 1 >= totalPages} onClick={() => onChange(page + 1)}>下一页</button>
  </nav>;
}
