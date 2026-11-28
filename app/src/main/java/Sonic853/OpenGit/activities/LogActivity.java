package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import androidx.appcompat.widget.Toolbar;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.CommitAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.io.IOException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revplot.PlotCommit;
import org.eclipse.jgit.revplot.PlotCommitList;
import org.eclipse.jgit.revplot.PlotLane;
import org.eclipse.jgit.revplot.PlotWalk;
import org.eclipse.jgit.revwalk.RevCommit;

public class LogActivity extends UpdatableActivity {
    public static final int COMMIT_SELECTED = 1;
    private Project mProject;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_log);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String id = getIntent().getStringExtra("id");
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        this.mProject = datasource.getProject(id);
        datasource.close();
        final ListView listLog = (ListView) findViewById(R.id.list_log);
        listLog.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id2) {
                PlotCommit<?> commit = (PlotCommit<?>) listLog.getAdapter().getItem(position);
                Intent intent = new Intent(LogActivity.this, CommitActivity.class);
                intent.putExtra("id", Integer.toString(LogActivity.this.mProject.getId()));
                intent.putExtra("commit", commit.getName());
                LogActivity.this.startActivityForResult(intent, 0);
            }
        });
        new AsyncTask<Void, Void, PlotCommitList<PlotLane>>() {
            @Override
            protected void onPreExecute() {
                LogActivity.this.findViewById(R.id.progress).setVisibility(View.VISIBLE);
            }

            @Override
            protected PlotCommitList<PlotLane> doInBackground(Void... params) {
                return LogActivity.this.initializeList();
            }

            @Override
            protected void onPostExecute(PlotCommitList<PlotLane> result) {
                LogActivity.this.findViewById(R.id.progress).setVisibility(View.GONE);
                if (result != null) {
                    ListView listLog2 = (ListView) LogActivity.this.findViewById(R.id.list_log);
                    listLog2.setAdapter((ListAdapter) new CommitAdapter(LogActivity.this, result));
                } else {
                    Toast.makeText(LogActivity.this, R.string.error_log, Toast.LENGTH_SHORT).show();
                    LogActivity.this.finish();
                }
            }
        }.execute(new Void[0]);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    private PlotCommitList<PlotLane> initializeList() {
        try (Repository repository = GitUtils.getRepository(mProject);
             PlotWalk revWalk = new PlotWalk(repository)) {
            PlotCommitList<PlotLane> plotCommitList = new PlotCommitList<>();
            ObjectId head = repository.resolve("HEAD");
            if (head == null) {
                return plotCommitList;
            }
            RevCommit startCommit = revWalk.parseCommit(head);
            revWalk.markStart(startCommit);
            plotCommitList.source(revWalk);
            plotCommitList.fillTo(Integer.MAX_VALUE);
            return plotCommitList;
        } catch (IOException e) {
            Log.e("Pocket Git", "", e);
            return null;
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode == 1) {
            String commit = data.getStringExtra("commit");
            Intent intent = new Intent();
            intent.putExtra("commit", commit);
            setResult(1, intent);
            finish();
        }
        super.onActivityResult(requestCode, resultCode, data);
    }
}
