package com.Sonic853.OpenGit.activities;

import android.os.AsyncTask;
import android.os.Bundle;
import androidx.appcompat.widget.Toolbar;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.BlameLineAdapter;
import com.Sonic853.OpenGit.data.BlameLine;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.eclipse.jgit.api.BlameCommand;
import org.eclipse.jgit.blame.BlameResult;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;

public class BlameActivity extends UpdatableActivity {
    private String mPath;
    private Project mProject;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_blame);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String id = getIntent().getStringExtra("id");
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        this.mProject = datasource.getProject(id);
        datasource.close();
        this.mPath = getIntent().getStringExtra("path");
        new AsyncTask<Void, Void, List<BlameLine>>() {
            @Override
            protected void onPreExecute() {
                BlameActivity.this.findViewById(R.id.progress).setVisibility(View.VISIBLE);
            }

            @Override
            protected List<BlameLine> doInBackground(Void... params) {
                return BlameActivity.this.update();
            }

            @Override
            protected void onPostExecute(List<BlameLine> result) {
                BlameActivity.this.findViewById(R.id.progress).setVisibility(View.GONE);
                if (result != null) {
                    ListView listView = (ListView) BlameActivity.this.findViewById(R.id.list_blame);
                    listView.setAdapter((ListAdapter) new BlameLineAdapter(BlameActivity.this, result));
                } else {
                    BlameActivity.this.finish();
                }
            }
        }.execute(new Void[0]);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    private List<BlameLine> update() {
        try {
            Repository repository = GitUtils.getRepository(this.mProject);
            ObjectId commitID = repository.resolve("HEAD");
            BlameCommand blameCommand = new BlameCommand(repository).setFilePath(this.mPath).setStartCommit(commitID);
            BlameResult result = blameCommand.call();
            List<BlameLine> blameList = readLines(this.mProject.getLocalPath() + "/" + this.mPath);
            int max = 0;
            for (BlameLine line : blameList) {
                max = Math.max(max, line.getLineText().length());
            }
            for (int i = 0; i < result.getResultContents().size(); i++) {
                if (result.getSourceLine(i) < blameList.size()) {
                    String commit = result.getSourceCommit(i).name().substring(0, 8);
                    String author = result.getSourceAuthor(i).getName();
                    blameList.get(i).setCommit(commit);
                    blameList.get(i).setAuthor(author);
                }
            }
            char[] charArray = new char[max];
            Arrays.fill(charArray, ' ');
            String str = new String(charArray);
            blameList.add(0, new BlameLine(str, "", ""));
            return blameList;
        } catch (IOException e) {
            Log.e("Pocket Git", "", e);
            Toast.makeText(this, R.string.error_read_file, Toast.LENGTH_SHORT).show();
            return null;
        } catch (Exception e2) {
            Log.e("Pocket Git", "", e2);
            Toast.makeText(this, R.string.error_blame, Toast.LENGTH_SHORT).show();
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

    public List<BlameLine> readLines(String filename) throws IOException {
        FileReader fileReader = new FileReader(filename);
        BufferedReader bufferedReader = new BufferedReader(fileReader);
        List<BlameLine> lines = new ArrayList<>();
        while (true) {
            String line = bufferedReader.readLine();
            if (line != null) {
                lines.add(new BlameLine(line, "", ""));
            } else {
                bufferedReader.close();
                return lines;
            }
        }
    }
}
