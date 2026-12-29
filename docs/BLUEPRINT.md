# GLOBALMARKET IQ — Complete Project Vision, Objective, Mission & Product Blueprint

**Product Name:** GLOBALMARKET IQ
**Platform:** Android Application
**Category:** AI-Powered Indian Stock Market Intelligence & Options Buying Advisory
**Primary Market:** Indian Stock Market
**Primary Indices:** NIFTY 50 & SENSEX
**Primary Data Provider:** Upstox API
**Product Philosophy:** Think • Analyse • Trade Smart

---

## 1. Project Introduction

GLOBALMARKET IQ is an AI-powered Indian stock market intelligence and options buying advisory application designed to help traders understand market conditions, identify high-quality trading opportunities, manage risk and make disciplined trading decisions.

The application combines real-time market data, technical analysis, derivatives information, market breadth, institutional activity, macroeconomic indicators, financial news and intelligent decision-making algorithms.

Its primary purpose is to transform complex market information into clear, understandable and actionable trading insights.

Instead of displaying disconnected indicators and market prices, GLOBALMARKET IQ aims to connect different market factors and explain their combined impact on NIFTY 50 and SENSEX.

The application is designed around six possible trading decisions:

- BUY CE
- BUY PE
- HOLD
- EXIT
- WAIT
- NO TRADE

The application is an advisory and analytical platform. It does not execute broker orders automatically and does not sell options.

---

## 2. Project Vision

To build a trusted, intelligent and transparent Indian market analysis platform that helps traders make better-informed decisions using verified market data, systematic analysis and disciplined risk management.

GLOBALMARKET IQ should become a platform where users can understand:

1. What is happening in the Indian market?
2. Why is the market moving?
3. Is the market bullish, bearish or sideways?
4. Which market factors support the current direction?
5. Is there a valid NIFTY or SENSEX option-buying opportunity?
6. Which CE or PE contract has suitable liquidity?
7. What is the possible entry premium?
8. Where should the stop loss be placed?
9. What are the target levels?
10. When should the position be held or exited?
11. When should the trader avoid taking a trade?

The long-term vision is to create an intelligent decision-support system that values accuracy, transparency and capital protection more than the number of trading signals.

---

## 3. Core Project Mission

To analyse the Indian financial market using genuine and verifiable data, identify high-quality NIFTY 50 and SENSEX options-buying opportunities, provide premium-based trade planning, and help users avoid unnecessary or unsafe trades.

The application must never generate a trading recommendation merely to appear active.

If the available evidence is insufficient, the correct recommendation must be WAIT or NO TRADE.

The system must prefer no trade over a misleading trade.

---

## 4. Primary Business Objectives

### Objective 1 — Genuine Market Intelligence

Collect and analyse actual market information from authorised data providers.

The system should use:

- Index spot prices.
- Intraday candles.
- Historical price data.
- Option premiums.
- Bid and ask prices.
- Open interest.
- Futures open interest.
- India VIX.
- Market breadth.
- Sector performance.
- Institutional activity.
- Currency and commodity data.
- Relevant financial news.

Every displayed market value must have a traceable source and timestamp.

### Objective 2 — NIFTY 50 Options Buying Advisory

Build a dedicated NIFTY option-buying analysis system.

It should identify:

- Potential BUY CE opportunities.
- Potential BUY PE opportunities.
- HOLD conditions.
- EXIT conditions.
- WAIT conditions.
- NO TRADE conditions.

The application should evaluate actual option contracts, not merely predict index direction.

### Objective 3 — SENSEX Options Buying Advisory

Build a separate SENSEX analysis and signal pipeline.

SENSEX must use:

- Genuine BSE index data.
- Correct BSE option contracts.
- Verified expiry.
- Correct strike.
- Actual option premium.
- Valid bid/ask.
- Real liquidity.
- Exchange timestamps.

NIFTY and SENSEX must never share incorrect contract identifiers or premiums.

If SENSEX data is not supported by the authorised provider, the application must honestly display UNAVAILABLE.

### Objective 4 — Premium-Based Trade Planning

Every trade setup must be calculated using the selected option contract's actual premium.

Required outputs:

- Selected index.
- CE or PE.
- Strike price.
- Expiry.
- Entry premium.
- Current premium.
- Stop loss.
- Target 1.
- Target 2.
- Trailing stop.
- Risk/reward ratio.
- Potential return.
- Signal timestamp.
- Confidence and supporting evidence.

Index points must never be confused with option premium.

### Objective 5 — Capital Protection

Risk management is more important than signal frequency.

The application must:

- Reject stale market data.
- Reject invalid option contracts.
- Avoid illiquid contracts.
- Validate bid/ask spread.
- Avoid expired contracts.
- Avoid unsupported market conditions.
- Prevent repeated BUY alerts.
- Provide clear EXIT conditions.
- Avoid false confidence.

No system can guarantee profits or eliminate trading losses.

---

## 5. Approved Trading Scope

The initial product scope is deliberately restricted.

| Instrument | Approved activity |
|---|---|
| NIFTY 50 | CE/PE option buying |
| SENSEX | CE/PE option buying |
| BANK NIFTY | Not in active trading scope |
| FIN NIFTY | Not in active trading scope |
| Individual stocks | Not in active trading scope |
| Short-option selling | Not allowed |
| Automatic broker orders | Not allowed |

The application must remain a read-only advisory system.

Users independently decide whether to place orders through their broker.

---

## 6. The 15 Market Intelligence Factors

GLOBALMARKET IQ uses a 15-factor framework to understand market direction and strength.

Each factor must have an actual data source, timestamp, validation rule and availability status.

### Factor 1 — FII Cash Activity

Analyse Foreign Institutional Investor / Foreign Portfolio Investor cash-market activity.

Purpose:

- Understand institutional buying and selling.
- Identify broad institutional participation.
- Evaluate daily institutional sentiment.

Data classification: Usually EOD.

### Factor 2 — DII Cash Activity

Analyse Domestic Institutional Investor activity.

Purpose:

- Understand domestic institutional participation.
- Compare FII and DII activity.
- Identify institutional support or selling pressure.

Data classification: Usually EOD.

### Factor 3 — GIFT NIFTY

Monitor GIFT NIFTY market direction.

Purpose:

- Understand offshore market sentiment.
- Identify potential gap-up or gap-down context.
- Compare offshore movement with Indian market conditions.

Data classification: Depends on the authorised provider.

### Factor 4 — US Markets

Analyse major US market benchmarks.

Relevant indices may include:

- S&P 500.
- Nasdaq.
- Dow Jones.

Purpose:

- Understand global risk sentiment.
- Identify overnight market influence.
- Assess international market direction.

Data classification: Market-session dependent.

### Factor 5 — India VIX

Analyse expected market volatility.

Purpose:

- Understand volatility conditions.
- Identify unusually high or low volatility.
- Adjust risk interpretation.
- Support option premium analysis.

Data source and freshness must be verified.

### Factor 6 — NIFTY Futures Open Interest

Analyse NIFTY futures price and open-interest changes.

Purpose:

- Identify long build-up.
- Identify short build-up.
- Identify short covering.
- Identify long unwinding.

Open-interest interpretations must consider both price and OI changes.

### Factor 7 — Option Chain PCR and Max Pain

Analyse:

- Put Open Interest.
- Call Open Interest.
- Put-Call Ratio.
- Strike-wise OI.
- Max Pain.

Purpose:

- Understand derivatives positioning.
- Identify potential support and resistance context.
- Evaluate option-chain sentiment.

PCR and Max Pain are analytical indicators, not guaranteed price predictions.

### Factor 8 — Call and Put Writing

Analyse changes in Call and Put Open Interest.

Purpose:

- Identify possible resistance zones.
- Identify possible support zones.
- Monitor OI additions and unwinding.
- Understand changes in derivatives positioning.

Do not classify every increase in OI as writing without validating the available data.

### Factor 9 — Market Breadth

Analyse market participation across:

- NIFTY 50 constituents.
- SENSEX constituents.
- NIFTY 500 constituents.

Purpose:

- Identify broad market strength.
- Detect divergence between index movement and constituent participation.
- Measure advancing and declining stocks.

Display actual constituent coverage.

### Factor 10 — Sector Breadth and Rotation

Analyse major Indian market sectors.

Purpose:

- Identify leading sectors.
- Identify weakening sectors.
- Understand sector rotation.
- Detect concentration of market strength.

Do not show a sector as fully analysed if constituent coverage is incomplete.

### Factor 11 — USD/INR

Monitor the Indian rupee against the US dollar.

Purpose:

- Understand currency movement.
- Monitor external market pressure.
- Provide macroeconomic context.

### Factor 12 — Crude Oil and US 10-Year Yield

Monitor:

- Brent crude.
- US 10-year Treasury yield.

Purpose:

- Understand inflation-related pressure.
- Evaluate external macroeconomic conditions.
- Provide broader market context.

Both values must have independent timestamps and source status.

### Factor 13 — India and US Financial News

Monitor important financial and macroeconomic developments.

Potential sources:

- RBI.
- SEBI.
- Government of India.
- PIB.
- Federal Reserve.
- White House.
- Authorised financial news providers.

Purpose:

- Identify significant economic developments.
- Understand policy announcements.
- Monitor market-moving events.
- Display relevant news with source and publication time.

News must not automatically become a BUY signal.

### Factor 14 — Index Technical Indicators

Analyse:

- EMA.
- RSI.
- MACD.
- VWAP.
- ATR.
- Price momentum.
- Trend strength.

Use validated price candles and actual volume where required.

Do not manufacture technical values when input data is missing.

### Factor 15 — Price Action and Support/Resistance

Analyse:

- Swing highs.
- Swing lows.
- Support.
- Resistance.
- Breakouts.
- Breakdowns.
- Retests.
- Candle structure.
- Price momentum.

Use actual historical and intraday price information.

---

## 7. Intelligent Decision Engine

The 15 factors must be combined through a documented decision-making framework.

The decision engine should consider:

1. Directional market trend.
2. Technical confirmation.
3. Derivatives positioning.
4. Volatility.
5. Market breadth.
6. Institutional activity.
7. Global market context.
8. News and event risk.
9. Option liquidity.
10. Actual premium behaviour.

Each factor must contribute only when its data is valid and available.

The decision engine must:

- Avoid double counting.
- Handle missing factors.
- Reject stale data.
- Separate LIVE from EOD.
- Explain the reason behind its decision.
- Display actual evidence supporting the recommendation.

A high score must not automatically guarantee a BUY signal.

The final signal requires independent option-contract validation.

---

## 8. Options Buying Signal System

The application should identify the best valid opportunity between CE and PE.

### BUY CE

Possible conditions:

- Bullish index structure.
- Valid technical confirmation.
- Supporting market breadth.
- Suitable derivatives evidence.
- Valid CE contract.
- Genuine live premium.
- Acceptable liquidity and spread.
- Positive risk/reward after costs.

### BUY PE

Possible conditions:

- Bearish index structure.
- Valid technical confirmation.
- Weak market breadth.
- Supporting derivatives evidence.
- Valid PE contract.
- Genuine live premium.
- Acceptable liquidity and spread.
- Positive risk/reward after costs.

### HOLD

Use when an existing advisory position remains valid and the required data is still trustworthy.

### EXIT

Use when:

- Stop loss is reached.
- Target or exit rule is satisfied.
- Trend invalidates the original setup.
- Risk conditions change.
- Required data becomes unsafe.

### WAIT

Use when market conditions are unclear or confirmation is incomplete.

### NO TRADE

Use when:

- Data is unavailable.
- Contract is invalid.
- Premium is stale.
- Liquidity is insufficient.
- Market conditions are unsafe.
- No suitable opportunity exists.

---

## 9. Options Contract Selection

The application should evaluate suitable contracts around ATM.

A possible analysis basket can include ATM and nearby strikes, such as ATM ±1 and ±2 strikes, subject to provider availability and liquidity.

Every selected contract must be validated for:

- Underlying.
- Exchange.
- Segment.
- Strike.
- CE/PE.
- Expiry.
- Lot size.
- Instrument key.
- LTP.
- Bid/ask.
- Quantity.
- Spread.
- Timestamp.
- Live subscription status.

The system must never select an expired or incorrect contract as a fallback.

---

## 10. Live Market Data Architecture

Upstox is the primary authorised market data integration.

The application should distinguish:

- LIVE.
- DELAYED.
- REST_SNAPSHOT.
- EOD.
- CACHED.
- STALE.
- DISCONNECTED.
- UNAUTHORIZED.
- MARKET_CLOSED.
- UNAVAILABLE.

Only verified live exchange ticks may be labelled LIVE.

REST option-chain data is a snapshot and must not be presented as a live WebSocket premium feed.

Every value must have:

- Source.
- Exchange timestamp.
- Receive timestamp.
- Freshness status.
- Validation status.

If a required source is unavailable, the application must fail closed.

---

## 11. Risk Management Engine

The application must provide disciplined trade planning.

Required calculations:

- Premium-based entry.
- Premium-based stop loss.
- Premium-based targets.
- Trailing stop.
- Maximum planned loss.
- Potential reward.
- Risk/reward.
- Estimated charges where reliable inputs are available.

Risk controls must account for:

- Bid/ask spread.
- Slippage.
- Liquidity.
- Volatility.
- Expiry risk.
- Sudden price movement.

The application should never promise a guaranteed profit, fixed win rate or guaranteed accuracy.

---

## 12. User Interface and Dashboard

The app should provide a professional, clean, fast and readable trading terminal.

### A. Market Dashboard

- NIFTY 50 spot.
- SENSEX spot.
- Market direction.
- Market status.
- Data freshness.
- Overall market summary.

### B. Options Chain

- CE and PE contracts.
- Strike.
- Expiry.
- LTP.
- Bid/ask.
- OI.
- Volume.
- Premium changes.
- Liquidity status.

### C. Signal Terminal

- BUY CE.
- BUY PE.
- HOLD.
- EXIT.
- WAIT.
- NO TRADE.

Show entry, stop loss, targets and supporting reasons.

### D. 15-Factor Intelligence

- All 15 factors.
- Actual source.
- Status.
- Timestamp.
- Factor contribution.
- Reason when unavailable.

### E. Diagnostics and Settings

- Upstox authentication.
- WebSocket connection.
- Instrument master.
- Data freshness.
- Provider errors.
- Notifications.
- App diagnostics.

UI must never show fake timestamps, incorrect index names or fabricated values.

---

## 13. Notification System

Provide timely local Android notifications for valid signal transitions.

A notification should include:

- Index.
- Contract.
- CE/PE.
- Strike.
- Expiry.
- Entry premium.
- Current premium.
- Stop loss.
- Target 1.
- Target 2.
- Risk/reward.
- Confidence.
- Data status.
- Timestamp.

Prevent duplicate alerts.

Do not send BUY notifications from stale, delayed or REST-only option premium data.

Notifications are advisory only and never execute broker orders.

---

## 14. Trade History and Performance Analytics

Maintain a transparent record of advisory signals.

Track:

- Signal creation time.
- Entry premium.
- Exit premium.
- Stop loss.
- Targets.
- Maximum favourable movement.
- Maximum adverse movement.
- Exit reason.
- Signal status.
- Data quality at signal time.

Measure performance using realistic assumptions about charges, spread and slippage.

Separate:

- Historical backtest.
- Replay testing.
- Forward shadow testing.
- Actual user-entered trade records.

Never mix simulated results with real user trades.

Never claim profitability based only on historical fitting.

---

## 15. AI Role and Responsibility

AI should help interpret market information and explain the decision engine's findings.

AI may:

- Summarise market conditions.
- Explain factor contributions.
- Explain bullish and bearish evidence.
- Describe why a signal is valid or rejected.
- Explain risk and uncertainty.
- Summarise financial news.

AI must not:

- Invent market prices.
- Invent option premiums.
- Fabricate provider responses.
- Pretend to have a live feed.
- Generate a BUY without validated inputs.
- Override mandatory risk controls.
- Guarantee profits.

The deterministic validation and risk engine must remain authoritative.

---

## 16. Security and Reliability

### Security requirements

- AndroidKeyStore protected credentials.
- AES-256-GCM encrypted token storage.
- No plaintext API tokens.
- No credentials in source control.
- Secure network communication.
- Correct logout and token invalidation.
- Safe cache clearing.
- Correct coroutine cancellation.
- Controlled reconnection.
- No sensitive information in logs.

### Reliability requirements

- Graceful handling of network failures.
- Clear unavailable states.
- Correct lifecycle management.
- Safe process restart.
- Database integrity.
- No fake fallback values.
- No hidden exception suppression.

---

## 17. Testing and Validation Mission

The application must be verified at multiple levels.

### Level 1 — Source Code Audit

Inspect architecture, data flow, signal validation and security.

### Level 2 — Unit Testing

Test calculations, contract validation, factor logic and state transitions.

### Level 3 — Integration Testing

Test actual API parsing, authentication, WebSocket and cache behaviour.

### Level 4 — Android Device Testing

Test installation, lifecycle, notifications, database and UI.

### Level 5 — Live Market Shadow Testing

During real market hours, verify:

- NIFTY live spot.
- SENSEX live spot.
- Correct option contracts.
- Actual live option premium.
- Exchange timestamps.
- Bid/ask.
- Signal validation.
- BUY/HOLD/EXIT transitions.
- Notifications.
- Feed interruption handling.

### Level 6 — Forward Performance Evaluation

Evaluate signal quality on unseen live market data.

Do not claim a system is ready for real trading until the necessary live data and device checks are completed.

---

## 18. Development Priorities

Development must follow this priority order:

**Priority 1 — Data correctness**
- Genuine provider data.
- Correct instruments.
- Correct expiry.
- Live premium validation.

**Priority 2 — Signal correctness**
- NIFTY CE/PE.
- SENSEX CE/PE.
- Premium-based entry and exits.
- Safe WAIT/NO TRADE rules.

**Priority 3 — Security**
- Token storage.
- Logout.
- Authentication.
- Cache invalidation.

**Priority 4 — Reliability**
- WebSocket.
- Database.
- Lifecycle.
- Notifications.

**Priority 5 — Market intelligence**
- All 15 factors.
- Scoring.
- Explanations.
- News and macro context.

**Priority 6 — UI and analytics**
- Professional dashboard.
- Trade history.
- Performance measurement.
- User experience.

Reliability and accuracy must always take precedence over adding new features.

---

## 19. Non-Negotiable Product Rules

1. No fake data.
2. No fake LIVE status.
3. No fabricated option premium.
4. No expired option contracts.
5. No incorrect NIFTY/SENSEX mapping.
6. No BUY signal without verified option premium.
7. No automatic broker orders.
8. No short-option selling.
9. No forced trading signal.
10. No hidden fallback score.
11. No fake factor availability.
12. No guaranteed profit claims.
13. No production release without security verification.
14. No live readiness claim without device and market-session verification.
15. If reliable data is unavailable, clearly report the blocker.

The safest decision is better than a false trading opportunity.

---

## 20. Long-Term Product Mission

The long-term mission is to build GLOBALMARKET IQ into a dependable Indian market intelligence platform.

Its development should eventually focus on:

- Higher-quality market data.
- Better option contract validation.
- Improved decision explainability.
- Reliable risk management.
- Forward signal-quality measurement.
- Transparent trade history.
- Strong Android security.
- Consistent live market monitoring.

Any future expansion into additional indices, stocks or strategies must require separate approval and verification.

---

## 21. Final Product Definition

GLOBALMARKET IQ is an Android-based, AI-assisted Indian market intelligence and options-buying advisory platform.

It analyses 15 market intelligence factors and validated market data to support NIFTY 50 and SENSEX CE/PE option-buying decisions.

Its primary purpose is not to generate the maximum number of trades.

Its primary purpose is to identify only those opportunities that meet strict data-quality, contract-validation, liquidity, technical and risk-management requirements.

When evidence is insufficient, it must recommend WAIT or NO TRADE.

**VISION:** Trusted Indian Market Intelligence.
**MISSION:** Real Data. Intelligent Analysis. Disciplined Decisions.
**CORE PHILOSOPHY:** Think • Analyse • Trade Smart.
**ULTIMATE OBJECTIVE:** Help traders make informed, transparent and risk-aware decisions without misleading them about data quality, market conditions or trading outcomes.
