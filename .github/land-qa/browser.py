"""Browser evidence from the running app. No routing, DOM state injection or simulated backend."""
import json
import os
import time
import traceback
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright

out = Path(os.environ["QA_EVIDENCE"]) / "interactive"
out.mkdir(parents=True, exist_ok=True)
runtime = Path(os.environ["QA_RUNTIME"])
cfg = json.loads((runtime / "connection.json").read_text())
initial = "Für das Landeshochwasserzentrum soll ein Portal Hochwasserwarnungen für die sächsische Elbe bereitstellen."
refined = ("Das Landeshochwasserzentrum bewertet Pegelmessungen und Vorhersagen für die sächsische Elbe. "
           "Es erstellt Hochwasserwarnungen für betroffene Behörden und die Öffentlichkeit. "
           "Die jeweils zuständige untere Wasserbehörde ruft die Alarmstufe für den Gewässerabschnitt aus. "
           "Das Portal zeigt Pegel, Messzeit, Vorhersagezeit, Warnung und ausgerufene Alarmstufe mit verantwortlicher Stelle. "
           "Prognose und beobachteter Scheitel werden getrennt dargestellt. "
           "Die Entscheidung über die Ausrufung verbleibt bei der zuständigen Behörde.")
observations = []
errors = []
traffic = []
status = {"requirement":initial, "reviewedWording":refined, "refinementSource":"human reviewer using Saxon LHWZ public case",
          "observations":observations,"consoleErrors":errors,"requests":traffic}
def save(name,value):
    (out/name).write_text(json.dumps(value,ensure_ascii=False,indent=2))
def flush():
    save("interactive-session.json",status)
def observe(stage,**details):
    observations.append({"stage":stage,**details})
    flush()
    print(stage, json.dumps(details, ensure_ascii=False)[:380], flush=True)
def short_error(error):
    return str(error).replace(cfg["password"],"[redacted]")[:520]
def screenshot(page,name,scroll=None):
    if scroll is not None and scroll.count() and scroll.first.is_visible():
        scroll.first.scroll_into_view_if_needed()
    page.screenshot(path=str(out/(name+".png")),timeout=15000)
def visible(page, selector):
    node=page.locator(selector).first
    if node.count() and node.is_visible():
        return node
def read_state(page):
    return page.evaluate("""() => {
      const s=window.TaxonomyState || {};
      const v=s.currentArchView;
      const r=s.analysisRecovery||{};
      const q=sel=>document.querySelector(sel);
      return {lastAnalysisStatus:s.lastAnalysisStatus||null, lastAnalyzedText:s.lastAnalyzedText||null,
        recoveryState:r.state||null, openQuestions:r.openQuestions?.length||0,
        currentScores:Object.keys(s.currentScores||{}).length,positive:Object.values(s.currentScores||{}).filter(n=>+n>0).length,
        modelElements:v?.includedElements?.length||0,modelRelationships:v?.includedRelationships?.length||0,
        scope:s.lastAnalysisScope,operation:s.analysisOperationId,
        messages:[q('#analysisNextStepText'),q('#statusArea'),q('#analysisScopeEvidence'),
          q('#analysisRecoveryBar'),q('#analysisRecoveryDialog[open]')].filter(n=>n&&n.getClientRects().length)
          .map(n=>n.innerText.trim().slice(0,1700)), workspace:window.TaxonomyAnalysisSession?.state?.().workspaceId||null,
        disabled:q('#analyzeBtn')?.disabled,
        visibleQuestions:r.openQuestions?.slice(0,8)||[]}
    }""")
def dismiss_onboarding(page):
    dismiss=visible(page,'#onboardingDismiss')
    if dismiss: dismiss.click(timeout=9000)
def start_run(page,wording,label,max_seconds):
    page.locator('#analyzeBtn').scroll_into_view_if_needed()
    if page.locator('#analyzeBtn').is_disabled():
        observe(label+"-disabled",state=read_state(page))
        return
    page.locator('#analyzeBtn').click()
    deadline=time.monotonic()+max_seconds
    previous=None
    once=False
    while time.monotonic()<deadline:
        page.wait_for_timeout(2200)
        state=read_state(page)
        signature=(state["lastAnalysisStatus"],state["recoveryState"],state["positive"],state["modelElements"])
        if signature!=previous:
            observe(label+"-progress",state=state)
            previous=signature
        dialog=visible(page,"#analysisRecoveryDialog[open]")
        if dialog:
            if not once:
                screenshot(page,label+"-review-dialog",dialog)
                observe(label+"-review-dialog",description=dialog.inner_text()[:2000])
                once=True
            # A paused model task is legitimate evidence. Keep completed responses, close the review for editing.
            for selector in ["#analysisRecoveryClose", "#analysisRecoveryCancelDialog"]:
                b=visible(page,selector)
                if b and b.is_enabled():
                    b.click()
                    break
            if state["recoveryState"] in ["PAUSED","STOPPED","CANCELLED","COMPLETED_WITH_GAPS"]:
                break
        if state["lastAnalysisStatus"] in ("SUCCESS","PARTIAL","ERROR","CANCELLED") and (
            state["lastAnalyzedText"]==wording or state["lastAnalysisStatus"] in ("PARTIAL","ERROR","CANCELLED")):
            break
        if state["recoveryState"] in ("COMPLETED_WITH_GAPS","STOPPED","CANCELLED","PAUSED"):
            break
    else:
        observe(label+"-time-budget",seconds=max_seconds,state=read_state(page))
        b=visible(page,'#cancelAnalysisBtn')
        if b and b.is_enabled():
            b.click()
            page.wait_for_timeout(1500)
    observe(label+"-outcome",state=read_state(page))
    screenshot(page,label+"-outcome",page.locator('#analysisNextSteps'))
def run(page):
    page.goto(cfg["url"]+"/login?lang=de",wait_until="domcontentloaded",timeout=60000)
    page.locator('input[name=username]').fill(cfg['username'])
    page.locator('input[name=password]').fill(cfg['password'])
    page.locator('input[name=password]').press("Enter")
    page.wait_for_url(lambda u: "/login" not in u,timeout=60000)
    page.goto(cfg['url']+'/?lang=de',wait_until='domcontentloaded')
    page.locator('#mainContent').wait_for(timeout=90000)
    page.wait_for_function("() => window.TaxonomyAnalysisSession?.state?.().ready === true", timeout=90000)
    dismiss_onboarding(page)
    tab=visible(page,'#applicationRequirementLink')
    if tab: tab.click()
    page.locator('#businessText').wait_for(timeout=15000)
    page.locator('#businessText').fill(initial)
    page.wait_for_timeout(1600)
    sc=page.locator('#analysisScopeControls')
    if sc.get_attribute('open') is None: sc.locator('summary').click()
    page.locator('#analysisTaxonomyRoots input').first.wait_for(timeout=40000)
    roots=page.locator('#analysisTaxonomyRoots input').all()
    available=[b.get_attribute("data-taxonomy-root") for b in roots]
    selected=[c for c in ["BP","IP","UA"] if c in available]
    if not selected: raise RuntimeError("No expected C3 taxonomy roots available: "+str(available))
    for b in roots: b.set_checked(b.get_attribute('data-taxonomy-root') in selected)
    page.locator('#includeArchitectureView').check()
    observe("selected-scope",availableRoots=available,reviewedRoots=selected,includeArchitecture=True)
    if sc.get_attribute('open') is not None: sc.locator('summary').click()
    panel=visible(page,'#analysisPreview')
    if panel:
        if panel.get_attribute('open') is None: panel.locator('summary').click()
        page.wait_for_timeout(1600)
        screenshot(page,"01-vorlaeufige-einordnung",panel)
        panel.screenshot(path=str(out/"public-review-preview.png"),timeout=12000)
        observe("typing-preview",visibleText=panel.inner_text()[:1500])
        if panel.get_attribute('open') is not None: panel.locator('summary').click()
    screenshot(page,"02-ausgangsanforderung",page.locator('#businessText'))
    start_run(page,initial,"03-erstanalyse",int(os.environ.get("QA_FIRST_RUN_SECONDS","210")))
    clarify=visible(page,"#analysisClarifyAction")
    if clarify and clarify.is_enabled():
        clarify.click()
        page.wait_for_timeout(500)
        dialog=visible(page,"#analysisRecoveryDialog[open]")
        observe("clarification-offered",visibleText=(dialog.inner_text() if dialog else page.locator('#analysisNextSteps').inner_text())[:1600])
        if dialog:
            close=visible(page,"#analysisRecoveryClose")
            if close and close.is_enabled(): close.click()
    # Preserve the provenance of the analyst's sourced clarification as a human edit.
    page.locator('#businessText').fill(refined)
    page.wait_for_timeout(800)
    observe("human-refinement",state=read_state(page))
    screenshot(page,"04-praezisierter-auftrag",page.locator('#businessText'))
    start_run(page,refined,"05-praezisierte-analyse",int(os.environ.get("QA_REFINED_RUN_SECONDS","360")))
    review_panel=visible(page,"#analysisNextSteps")
    if review_panel: review_panel.screenshot(path=str(out/"public-review-ergebnis.png"),timeout=12000)
    captured=page.evaluate("""() => {
      const s=window.TaxonomyState||{}, selected=['currentArchView','lastAnalyzedText','currentScores','currentReasons',
      'lastAnalysisStatus','analysisOperationId','currentRelationSearchReport','lastAnalysisScope','lastAnalysisLanguage','lastAnalysisProvider',
      'currentNodeAssessments','currentScoreDetails','lastAnalysisDurationMillis','scoreSemanticsVersion'];
      const payload=Object.fromEntries(selected.map(k=>[k,s[k]??null]));
      const c=window.__TaxonomyAnalysisSessionContext;
      if(c?.matchesAnalysisReference?.()) payload.analysisReference=c.runtime.analysisReference;
      return payload;
    }""")
    save("analysis-state.json",captured)
    arch=visible(page,"#applicationArchitectureLink")
    if arch and arch.is_enabled(): arch.click()
    page.wait_for_timeout(1300)
    target=page.locator('#tab-architecture')
    if target.count() and target.is_visible():
        screenshot(page,"06-architektur-desktop",target)
        observe("architecture-desktop",visibleText=target.inner_text()[:2300],state=read_state(page))
        page.set_viewport_size({"width":390,"height":844})
        screenshot(page,"07-architektur-mobil",target)
        observe("mobile-layout",geometry=page.evaluate("() => ({viewport:innerWidth,contentWidth:document.documentElement.scrollWidth})"))
    final=read_state(page)
    status["actualFinalState"]=final
    flush()
    if final["lastAnalysisStatus"] is None and not final["recoveryState"] and final["currentScores"]==0:
        raise RuntimeError("No interactive analysis outcome was observed")
with sync_playwright() as pw:
    browser=pw.chromium.launch(headless=True,args=["--no-sandbox","--disable-dev-shm-usage"])
    page=browser.new_page(locale="de-DE",viewport={"width":1440,"height":1000})
    page.set_default_timeout(16000)
    page.on("pageerror",lambda error:(errors.append(short_error(error)),flush()))
    page.on("response",lambda resp: traffic.append({"path":urlsplit(resp.url).path,"status":resp.status})
        if ("/api/analyze" in resp.url or "/api/analysis-" in resp.url or "/api/copilot" in resp.url) and len(traffic)<260 else None)
    # Only local ephemeral records exist. Confirming a discard returns from an interrupted draft to its revised wording.
    page.on("dialog",lambda dialog: dialog.accept())
    try: run(page)
    except Exception as exc:
        status["driverError"]=short_error(exc)
        try:
            if not urlsplit(page.url).path.endswith('/login'):
                screenshot(page,"failure")
                status["failureState"]=read_state(page)
                status["visibleDialogs"]=[entry[:1200] for entry in page.locator("dialog[open]").all_inner_texts()]
        except Exception: pass
        flush()
        raise
    finally:
        flush()
        browser.close()
