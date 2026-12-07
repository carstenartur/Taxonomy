import {chromium} from 'playwright';
import {writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';

const [origin,cdp,resultPath,evidence]=process.argv.slice(2);
const browser=cdp ? await chromium.connectOverCDP(cdp) : await chromium.launch({
    headless:true,executablePath:process.env.CHROMIUM_EXECUTABLE,args:['--no-sandbox','--disable-dev-shm-usage']});
const context=cdp ? browser.contexts()[0] : await browser.newContext();
const page=await context.newPage();
const result={browserErrors:[]};
page.on('pageerror',error=>result.browserErrors.push(String(error)));
const field=name=>page.locator('#editorBuildingBlocks'+name);
async function review(){
    await field('InstallPreview').click();
    await field('Review').waitFor({state:'visible'});
}
async function accept(revision){
    await field('Accept').click();
    await page.waitForFunction(value=>window.blockView?.document.context.revision===value,revision);
}
async function version(number){
    const option=await field('Block').locator('option').evaluateAll((nodes,version)=>nodes.find(node=>node.textContent.includes(' · case-service · '+version))?.value,number);
    if(option===undefined) throw new Error('Published version '+number+' was not listed');
    await field('Block').selectOption(option);
}
try{
    await page.goto(origin+'/');
    await page.locator('input[name="username"]').fill('alice');
    await page.locator('input[name="password"]').fill('browser-password');
    await page.locator('button[type="submit"]').click();
    await page.waitForFunction(()=>window.blockView?.mayEdit);
    result.loginSucceeded=true;
    await field('Panel').locator('summary').first().click();
    await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksSourceRepository').options.length>1);
    result.sourceOptions=await field('SourceRepository').locator('option').evaluateAll(nodes=>nodes.map(node=>node.value));
    await field('SourceRepository').selectOption('publisher'); await field('LoadCatalogue').click();
    await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksBlock').options.length>1);
    await version('1'); result.interfaceOptions=await field('Bindings').textContent();
    await field('Bindings').locator('select').selectOption('local');
    await field('InstanceId').fill('procurement'); await field('InstallRationale').fill('Reuse the published case service');
    await review(); result.firstReview=await field('Changes').textContent();
    await accept(1); result.firstRevision=await page.evaluate(()=>window.blockView.document.context.revision);
    await page.waitForFunction(()=>Array.from(document.getElementById('editorBuildingBlocksInstalled').options).some(option=>option.value==='procurement'));
    await field('Installed').selectOption('procurement'); await field('LoadCatalogue').click();
    await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksBlock').options.length>1);
    await version('2'); await field('InstallRationale').fill('Upgrade the same instance to reviewed version two');
    await review(); await accept(2); result.secondRevision=await page.evaluate(()=>window.blockView.document.context.revision);
    await page.evaluate(async()=>{
        await TaxonomyApiClient.requestJson('/fixture/local-edit',{method:'POST'},{retries:0});
        await window.reloadBlockView();
    });
    await field('Installed').selectOption('procurement'); await field('LoadCatalogue').click();
    await page.waitForFunction(()=>document.getElementById('editorBuildingBlocksBlock').options.length>1);
    await version('1'); await field('InstallRationale').fill('Review another version while retaining local decisions');
    await review(); result.conflict=await field('Conflicts').textContent();
    result.conflictAcceptDisabled=await field('Accept').isDisabled();
    await field('Cancel').click();
    await field('Publication').locator('summary').click();
    await field('BlockId').fill('consumer-fragment'); await field('Version').fill('1');
    await field('Title').fill('Local consumer fragment'); await field('Description').fill('Awaiting normal publication');
    await field('Elements').locator('input[value="local"]').check();
    await field('PublishRationale').fill('Prepare this local graph for separate repository publication');
    await field('PublishPreview').click(); await field('Review').waitFor({state:'visible'}); await accept(4);
    result.publicationReceipt=await field('Receipt').textContent();
    await page.screenshot({path:resolve(evidence,'building-block-browser.png'),fullPage:true});
    await writeFile(resultPath,JSON.stringify(result,null,2));
}catch(error){
    await page.screenshot({path:resolve(evidence,'failure.png'),fullPage:true}).catch(()=>{});
    await writeFile(resolve(evidence,'failure.html'),await page.content()).catch(()=>{});
    console.error(JSON.stringify({url:page.url(),browserErrors:result.browserErrors,
        visibleError:await field('Error').textContent().catch(()=>null)},null,2));
    throw error;
}finally{
    await page.close(); await browser.close();
}
